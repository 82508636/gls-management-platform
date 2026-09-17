[CmdletBinding()]
param(
    [switch]$Repair
)

$ErrorActionPreference = "Stop"
$repositoryRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$templatePath = Join-Path $repositoryRoot ".env.example"
$targetPath = Join-Path $repositoryRoot ".env"
$composeProject = "gls-management-platform"

if ((Test-Path -LiteralPath $targetPath) -and -not $Repair) {
    throw "O ficheiro .env já existe. Não foi alterado."
}
if ($Repair -and -not (Test-Path -LiteralPath $targetPath)) {
    throw "O ficheiro .env ainda não existe. Execute o inicializador sem -Repair primeiro."
}
$inputPath = if ($Repair) { $targetPath } else { $templatePath }

$secretNames = [System.Collections.Generic.HashSet[string]]::new(
    [string[]]@(
        "PICKUP_POSTGRES_PASSWORD",
        "CUSTOMER_POSTGRES_PASSWORD",
        "WORKFORCE_POSTGRES_PASSWORD",
        "IDENTITY_POSTGRES_PASSWORD",
        "CATALOG_POSTGRES_PASSWORD",
        "PRICING_POSTGRES_PASSWORD",
        "SHIPMENT_POSTGRES_PASSWORD",
        "KEYCLOAK_ADMIN_PASSWORD",
        "KEYCLOAK_JML_CLIENT_SECRET"
    ),
    [StringComparer]::Ordinal
)

function New-LocalSecret {
    $bytes = [byte[]]::new(32)
    $generator = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $generator.GetBytes($bytes)
    } finally {
        $generator.Dispose()
    }
    return [Convert]::ToBase64String($bytes).TrimEnd("=").Replace("+", "-").Replace("/", "_")
}

function Get-ComposeContainerId([string]$Service) {
    $containerId = @(& docker ps --all `
        --filter "label=com.docker.compose.project=$composeProject" `
        --filter "label=com.docker.compose.service=$Service" `
        --format "{{.ID}}" 2>$null | Select-Object -First 1)
    if ($containerId.Count -eq 0 -or [string]::IsNullOrWhiteSpace([string]$containerId[0])) {
        return $null
    }
    return [string]$containerId[0]
}

function Get-ContainerEnvironmentValue([string]$Service, [string]$Variable) {
    $containerId = Get-ComposeContainerId -Service $Service
    if ([string]::IsNullOrWhiteSpace($containerId)) {
        return $null
    }

    $environmentJson = & docker inspect $containerId --format "{{json .Config.Env}}" 2>$null
    if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($environmentJson)) {
        return $null
    }
    $prefix = "$Variable="
    $entry = @($environmentJson | ConvertFrom-Json | Where-Object {
        ([string]$_).StartsWith($prefix, [StringComparison]::Ordinal)
    } | Select-Object -First 1)
    if ($entry.Count -eq 0) {
        return $null
    }
    return ([string]$entry[0]).Substring($prefix.Length)
}

function Reset-KeycloakJmlClientSecret(
    [string]$AdminUsername,
    [string]$AdminPassword,
    [string]$Volume
) {
    $containerId = Get-ComposeContainerId -Service "keycloak"
    if ([string]::IsNullOrWhiteSpace($containerId)) {
        throw "O volume do Keycloak existe, mas o contentor anterior do Keycloak não está disponível. Não é possível rodar o segredo JML sem as credenciais e a configuração desse contentor."
    }

    $wasRunning = (& docker inspect $containerId --format "{{.State.Running}}" 2>$null) -eq "true"
    try {
        if (-not $wasRunning) {
            Write-Host "A iniciar temporariamente o Keycloak existente para rodar o segredo JML..." -ForegroundColor Yellow
            & docker start $containerId *> $null
            if ($LASTEXITCODE -ne 0) {
                throw "Não foi possível iniciar o contentor Keycloak existente."
            }
        }

        $publishedPort = @(& docker port $containerId "8080/tcp" 2>$null | Select-Object -First 1)
        if ($publishedPort.Count -eq 0 -or ([string]$publishedPort[0]) -notmatch ':(\d+)$') {
            throw "O contentor Keycloak existente não publica a porta 8080. Inicie-o com o perfil de desenvolvimento antes de repetir."
        }
        $keycloakBaseUrl = "http://127.0.0.1:$($Matches[1])"

        $ready = $false
        for ($attempt = 1; $attempt -le 60; $attempt++) {
            try {
                Invoke-RestMethod -Method Get -Uri "$keycloakBaseUrl/realms/ltft/.well-known/openid-configuration" -TimeoutSec 3 | Out-Null
                $ready = $true
                break
            } catch {
                Start-Sleep -Seconds 2
            }
        }
        if (-not $ready) {
            throw "O Keycloak existente não ficou disponível para a rotação do segredo JML."
        }

        $recoveryUsername = $null
        $recoveredAdminPassword = $AdminPassword
        try {
            $tokenResponse = Invoke-RestMethod -Method Post `
                -Uri "$keycloakBaseUrl/realms/master/protocol/openid-connect/token" `
                -ContentType "application/x-www-form-urlencoded" `
                -Body @{
                    client_id = "admin-cli"
                    username = $AdminUsername
                    password = $AdminPassword
                    grant_type = "password"
                }
        } catch {
            Write-Host "A password administrativa mudou desde a criação do contentor. A criar uma conta temporária de recuperação..." -ForegroundColor Yellow
            $recoveryUsername = "ltft-recovery-$PID"
            $recoveryPassword = New-LocalSecret
            $keycloakImage = & docker inspect $containerId --format "{{.Config.Image}}" 2>$null
            if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($keycloakImage)) {
                throw "Não foi possível identificar a imagem do contentor Keycloak existente."
            }

            & docker stop $containerId *> $null
            if ($LASTEXITCODE -ne 0) {
                throw "Não foi possível parar o Keycloak para criar a conta temporária de recuperação."
            }

            try {
                $env:LTFT_KEYCLOAK_RECOVERY_PASSWORD = $recoveryPassword
                & docker run --rm `
                    --volume "${Volume}:/opt/keycloak/data" `
                    --env LTFT_KEYCLOAK_RECOVERY_PASSWORD `
                    $keycloakImage bootstrap-admin user `
                    --username $recoveryUsername `
                    --password:env LTFT_KEYCLOAK_RECOVERY_PASSWORD `
                    --no-prompt *> $null
                if ($LASTEXITCODE -ne 0) {
                    throw "O Keycloak não conseguiu criar a conta administrativa temporária no volume existente."
                }
            } finally {
                Remove-Item Env:LTFT_KEYCLOAK_RECOVERY_PASSWORD -ErrorAction SilentlyContinue
            }

            & docker start $containerId *> $null
            if ($LASTEXITCODE -ne 0) {
                throw "Não foi possível reiniciar o Keycloak depois da recuperação administrativa."
            }
            $readyAfterRecovery = $false
            for ($attempt = 1; $attempt -le 60; $attempt++) {
                try {
                    Invoke-RestMethod -Method Get -Uri "$keycloakBaseUrl/realms/ltft/.well-known/openid-configuration" -TimeoutSec 3 | Out-Null
                    $readyAfterRecovery = $true
                    break
                } catch {
                    Start-Sleep -Seconds 2
                }
            }
            if (-not $readyAfterRecovery) {
                throw "O Keycloak não ficou disponível depois da recuperação administrativa."
            }

            $tokenResponse = Invoke-RestMethod -Method Post `
                -Uri "$keycloakBaseUrl/realms/master/protocol/openid-connect/token" `
                -ContentType "application/x-www-form-urlencoded" `
                -Body @{
                    client_id = "admin-cli"
                    username = $recoveryUsername
                    password = $recoveryPassword
                    grant_type = "password"
                }
            if ([string]::IsNullOrWhiteSpace([string]$tokenResponse.access_token)) {
                throw "A conta temporária não conseguiu obter um token administrativo."
            }

            $recoveryHeaders = @{ Authorization = "Bearer $($tokenResponse.access_token)" }
            $encodedAdminUsername = [Uri]::EscapeDataString($AdminUsername)
            $adminUsers = @(Invoke-RestMethod -Method Get -Headers $recoveryHeaders `
                -Uri "$keycloakBaseUrl/admin/realms/master/users?username=$encodedAdminUsername&exact=true")
            $adminUser = @($adminUsers | Where-Object { $_.username -eq $AdminUsername } | Select-Object -First 1)
            if ($adminUser.Count -eq 0) {
                Invoke-RestMethod -Method Post -Headers $recoveryHeaders -ContentType "application/json" `
                    -Uri "$keycloakBaseUrl/admin/realms/master/users" `
                    -Body (@{ username = $AdminUsername; enabled = $true } | ConvertTo-Json) | Out-Null
                $adminUsers = @(Invoke-RestMethod -Method Get -Headers $recoveryHeaders `
                    -Uri "$keycloakBaseUrl/admin/realms/master/users?username=$encodedAdminUsername&exact=true")
                $adminUser = @($adminUsers | Where-Object { $_.username -eq $AdminUsername } | Select-Object -First 1)
                if ($adminUser.Count -eq 0) {
                    throw "Não foi possível recriar a conta administrativa permanente '$AdminUsername'."
                }
                $adminRole = Invoke-RestMethod -Method Get -Headers $recoveryHeaders `
                    -Uri "$keycloakBaseUrl/admin/realms/master/roles/admin"
                Invoke-RestMethod -Method Post -Headers $recoveryHeaders -ContentType "application/json" `
                    -Uri "$keycloakBaseUrl/admin/realms/master/users/$($adminUser[0].id)/role-mappings/realm" `
                    -Body (ConvertTo-Json -InputObject @($adminRole)) | Out-Null
            }

            $recoveredAdminPassword = New-LocalSecret
            Invoke-RestMethod -Method Put -Headers $recoveryHeaders -ContentType "application/json" `
                -Uri "$keycloakBaseUrl/admin/realms/master/users/$($adminUser[0].id)/reset-password" `
                -Body (@{ type = "password"; value = $recoveredAdminPassword; temporary = $false } | ConvertTo-Json) | Out-Null

            $tokenResponse = Invoke-RestMethod -Method Post `
                -Uri "$keycloakBaseUrl/realms/master/protocol/openid-connect/token" `
                -ContentType "application/x-www-form-urlencoded" `
                -Body @{
                    client_id = "admin-cli"
                    username = $AdminUsername
                    password = $recoveredAdminPassword
                    grant_type = "password"
                }
            if ([string]::IsNullOrWhiteSpace([string]$tokenResponse.access_token)) {
                throw "A conta administrativa permanente não ficou utilizável depois da redefinição da password."
            }

            $permanentHeaders = @{ Authorization = "Bearer $($tokenResponse.access_token)" }
            $encodedRecoveryUsername = [Uri]::EscapeDataString($recoveryUsername)
            $recoveryUsers = @(Invoke-RestMethod -Method Get -Headers $permanentHeaders `
                -Uri "$keycloakBaseUrl/admin/realms/master/users?username=$encodedRecoveryUsername&exact=true")
            $recoveryUser = @($recoveryUsers | Where-Object { $_.username -eq $recoveryUsername } | Select-Object -First 1)
            if ($recoveryUser.Count -ne 1) {
                throw "Não foi possível localizar com segurança a conta administrativa temporária para a remover."
            }
            Invoke-RestMethod -Method Delete -Headers $permanentHeaders `
                -Uri "$keycloakBaseUrl/admin/realms/master/users/$($recoveryUser[0].id)" | Out-Null
        }
        if ([string]::IsNullOrWhiteSpace([string]$tokenResponse.access_token)) {
            throw "O Keycloak não devolveu um token administrativo para a rotação do segredo JML."
        }

        $headers = @{ Authorization = "Bearer $($tokenResponse.access_token)" }
        $clients = @(Invoke-RestMethod -Method Get -Headers $headers `
            -Uri "$keycloakBaseUrl/admin/realms/ltft/clients?clientId=ltft-jml-service")
        $client = @($clients | Where-Object { $_.clientId -eq "ltft-jml-service" } | Select-Object -First 1)
        if ($client.Count -eq 0 -or [string]::IsNullOrWhiteSpace([string]$client[0].id)) {
            throw "O cliente confidencial 'ltft-jml-service' não existe no realm 'ltft'."
        }

        Write-Host "A rodar o segredo do cliente JML no Keycloak existente..." -ForegroundColor Yellow
        $credential = Invoke-RestMethod -Method Post -Headers $headers `
            -Uri "$keycloakBaseUrl/admin/realms/ltft/clients/$($client[0].id)/client-secret"
        if ([string]::IsNullOrWhiteSpace([string]$credential.value)) {
            throw "O Keycloak não devolveu o novo segredo do cliente JML."
        }
        return [PSCustomObject]@{
            JmlSecret = [string]$credential.value
            AdminPassword = $recoveredAdminPassword
        }
    } finally {
        $isRunningNow = (& docker inspect $containerId --format "{{.State.Running}}" 2>$null) -eq "true"
        if ($wasRunning -and -not $isRunningNow) {
            & docker start $containerId *> $null
        } elseif (-not $wasRunning -and $isRunningNow) {
            & docker stop $containerId *> $null
        }
    }
}

function Set-PostgresVolumePassword(
    [string]$Volume,
    [string]$Service,
    [string]$Database,
    [string]$User,
    [string]$NewPassword
) {
    if ($User -notmatch '^[a-z][a-z0-9_]*$' -or $Database -notmatch '^[a-z][a-z0-9_]*$') {
        throw "Nome de utilizador ou base inválido para recuperação do volume $Volume."
    }

    $statement = "ALTER ROLE `"$User`" WITH PASSWORD '$($NewPassword.Replace("'", "''"))';"
    $existingContainer = Get-ComposeContainerId -Service $Service
    if (-not [string]::IsNullOrWhiteSpace($existingContainer)) {
        $wasRunning = (& docker inspect $existingContainer --format "{{.State.Running}}" 2>$null) -eq "true"
        try {
            if (-not $wasRunning) {
                & docker start $existingContainer *> $null
                if ($LASTEXITCODE -ne 0) {
                    throw "Não foi possível iniciar o contentor $Service para sincronizar a password."
                }
            }
            $ready = $false
            for ($attempt = 1; $attempt -le 30; $attempt++) {
                & docker exec $existingContainer pg_isready --username $User --dbname $Database *> $null
                if ($LASTEXITCODE -eq 0) {
                    $ready = $true
                    break
                }
                Start-Sleep -Seconds 2
            }
            if (-not $ready) {
                throw "A base $Database não ficou disponível para sincronizar a password."
            }
            Write-Host "A sincronizar a password da base $Database no contentor existente..." -ForegroundColor Yellow
            $statement | & docker exec --interactive $existingContainer psql `
                --set ON_ERROR_STOP=1 --username $User --dbname $Database *> $null
            if ($LASTEXITCODE -ne 0) {
                throw "Não foi possível sincronizar a password da base $Database."
            }
            return
        } finally {
            if (-not $wasRunning) {
                & docker stop $existingContainer *> $null
            }
        }
    }

    $temporaryContainer = "ltft-secret-recovery-$($Service.Replace('-postgres', ''))-$PID"
    Write-Host "A recuperar o volume $Volume e a rodar a respetiva password..." -ForegroundColor Yellow
    try {
        & docker run --detach --name $temporaryContainer `
            --volume "${Volume}:/var/lib/postgresql/data" `
            postgres:16-alpine *> $null
        if ($LASTEXITCODE -ne 0) {
            throw "Não foi possível iniciar o contentor temporário para $Volume."
        }

        $ready = $false
        for ($attempt = 1; $attempt -le 30; $attempt++) {
            & docker exec $temporaryContainer pg_isready --username $User --dbname $Database *> $null
            if ($LASTEXITCODE -eq 0) {
                $ready = $true
                break
            }
            Start-Sleep -Seconds 2
        }
        if (-not $ready) {
            throw "A base $Database do volume $Volume não ficou disponível para rotação."
        }

        $statement | & docker exec --interactive $temporaryContainer psql `
            --set ON_ERROR_STOP=1 --username $User --dbname $Database *> $null
        if ($LASTEXITCODE -ne 0) {
            throw "Não foi possível rodar a password no volume $Volume."
        }
    } finally {
        & docker rm --force $temporaryContainer *> $null
    }
}

& docker info *> $null
if ($LASTEXITCODE -ne 0) {
    throw "O Docker Engine tem de estar ativo para confirmar se existem volumes ou credenciais locais anteriores."
}

$sources = @{
    PICKUP_POSTGRES_PASSWORD = @{ Service = "pickup-postgres"; Variable = "POSTGRES_PASSWORD"; Volume = "${composeProject}_pickup-postgres-data"; Kind = "postgres"; Database = "pickup"; User = "pickup" }
    CUSTOMER_POSTGRES_PASSWORD = @{ Service = "customer-postgres"; Variable = "POSTGRES_PASSWORD"; Volume = "${composeProject}_customer-postgres-data"; Kind = "postgres"; Database = "customer"; User = "customer" }
    WORKFORCE_POSTGRES_PASSWORD = @{ Service = "workforce-postgres"; Variable = "POSTGRES_PASSWORD"; Volume = "${composeProject}_workforce-postgres-data"; Kind = "postgres"; Database = "workforce"; User = "workforce" }
    IDENTITY_POSTGRES_PASSWORD = @{ Service = "identity-postgres"; Variable = "POSTGRES_PASSWORD"; Volume = "${composeProject}_identity-postgres-data"; Kind = "postgres"; Database = "identity"; User = "identity" }
    CATALOG_POSTGRES_PASSWORD = @{ Service = "catalog-postgres"; Variable = "POSTGRES_PASSWORD"; Volume = "${composeProject}_catalog-postgres-data"; Kind = "postgres"; Database = "catalog"; User = "catalog" }
    PRICING_POSTGRES_PASSWORD = @{ Service = "pricing-postgres"; Variable = "POSTGRES_PASSWORD"; Volume = "${composeProject}_pricing-postgres-data"; Kind = "postgres"; Database = "pricing"; User = "pricing" }
    SHIPMENT_POSTGRES_PASSWORD = @{ Service = "shipment-postgres"; Variable = "POSTGRES_PASSWORD"; Volume = "${composeProject}_shipment-postgres-data"; Kind = "postgres"; Database = "shipment"; User = "shipment" }
    KEYCLOAK_ADMIN_PASSWORD = @{ Service = "keycloak"; Variable = "KC_BOOTSTRAP_ADMIN_PASSWORD"; Volume = "${composeProject}_keycloak-data"; Kind = "keycloak" }
    KEYCLOAK_JML_CLIENT_SECRET = @{ Service = "identity-service"; Variable = "KEYCLOAK_JML_CLIENT_SECRET"; Volume = "${composeProject}_keycloak-data"; Kind = "keycloak" }
}

$volumeNames = @(& docker volume ls --format "{{.Name}}")
$existingSecrets = @{}
$postgresRotations = @()
$keycloakJmlRotationNeeded = $false
$fileSecrets = @{}
if ($Repair) {
    foreach ($line in Get-Content -LiteralPath $targetPath) {
        if ($line -match '^([A-Z][A-Z0-9_]*)=(.*)$' -and $secretNames.Contains($Matches[1])) {
            $fileSecrets[$Matches[1]] = $Matches[2]
        }
    }
}
foreach ($name in $secretNames) {
    $source = $sources[$name]
    $existing = if ($Repair -and $fileSecrets.ContainsKey($name)) {
        $fileSecrets[$name]
    } else {
        Get-ContainerEnvironmentValue -Service $source.Service -Variable $source.Variable
    }
    if ($name -eq "KEYCLOAK_ADMIN_PASSWORD" -and [string]::IsNullOrWhiteSpace($existing)) {
        # Compatibilidade com contentores criados por versões anteriores do Compose/Keycloak.
        $existing = Get-ContainerEnvironmentValue -Service "keycloak" -Variable "KEYCLOAK_ADMIN_PASSWORD"
    }
    if (-not [string]::IsNullOrWhiteSpace($existing)) {
        $existingSecrets[$name] = $existing
        if ($source.Kind -eq "postgres" -and $volumeNames -contains $source.Volume) {
            $postgresRotations += @{ Name = $name; Source = $source; Password = $existing }
        }
        continue
    }
    if ($volumeNames -contains $source.Volume) {
        if ($source.Kind -eq "postgres") {
            $postgresRotations += @{ Name = $name; Source = $source }
            continue
        }
        if ($name -eq "KEYCLOAK_JML_CLIENT_SECRET") {
            $keycloakJmlRotationNeeded = $true
            continue
        }
        throw "Existe o volume $($source.Volume), mas já não existe um contentor do qual recuperar $name. Reponha o contentor anterior ou confirme a rotação/reset dos volumes antes de continuar."
    }
}

# Só altera bases depois de confirmar que não existe outro volume irrecuperável.
if ($keycloakJmlRotationNeeded) {
    if (-not $existingSecrets.ContainsKey("KEYCLOAK_ADMIN_PASSWORD")) {
        throw "Não foi possível recuperar a password administrativa necessária para preservar o volume do Keycloak e rodar o segredo JML."
    }
    $adminUsername = Get-ContainerEnvironmentValue -Service "keycloak" -Variable "KC_BOOTSTRAP_ADMIN_USERNAME"
    if ([string]::IsNullOrWhiteSpace($adminUsername)) {
        $adminUsername = Get-ContainerEnvironmentValue -Service "keycloak" -Variable "KEYCLOAK_ADMIN"
    }
    if ([string]::IsNullOrWhiteSpace($adminUsername)) {
        $adminUsername = "admin"
    }
    $keycloakSecrets = Reset-KeycloakJmlClientSecret `
        -AdminUsername $adminUsername `
        -AdminPassword $existingSecrets["KEYCLOAK_ADMIN_PASSWORD"] `
        -Volume $sources["KEYCLOAK_JML_CLIENT_SECRET"].Volume
    $existingSecrets["KEYCLOAK_ADMIN_PASSWORD"] = $keycloakSecrets.AdminPassword
    $existingSecrets["KEYCLOAK_JML_CLIENT_SECRET"] = $keycloakSecrets.JmlSecret
}

foreach ($rotation in $postgresRotations) {
    $source = $rotation.Source
    $newPassword = if ([string]::IsNullOrWhiteSpace([string]$rotation.Password)) {
        New-LocalSecret
    } else {
        [string]$rotation.Password
    }
    Set-PostgresVolumePassword -Volume $source.Volume -Service $source.Service `
        -Database $source.Database -User $source.User -NewPassword $newPassword
    $existingSecrets[$rotation.Name] = $newPassword
}

$output = foreach ($line in Get-Content -LiteralPath $inputPath) {
    if ($line -match '^([A-Z][A-Z0-9_]*)=') {
        $name = $Matches[1]
        if ($secretNames.Contains($name)) {
            $value = if ($existingSecrets.ContainsKey($name)) { $existingSecrets[$name] } else { New-LocalSecret }
            "$name=$value"
            continue
        }
    }
    $line
}

[IO.File]::WriteAllLines($targetPath, [string[]]$output, [Text.UTF8Encoding]::new($false))
if ($Repair) {
    Write-Host "Passwords locais sincronizadas com o .env sem apagar os dados. Os valores não foram apresentados." -ForegroundColor Green
} else {
    Write-Host "Ficheiro .env criado. Foram preservados $($existingSecrets.Count) segredos de contentores existentes; os restantes foram gerados aleatoriamente. Os valores não foram apresentados." -ForegroundColor Green
}
