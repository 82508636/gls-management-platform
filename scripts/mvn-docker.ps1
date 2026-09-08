[CmdletBinding()]
param(
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$MavenArguments = @("clean", "test")
)

$ErrorActionPreference = "Stop"
$repositoryRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path

if ($MavenArguments.Count -eq 0) {
    $MavenArguments = @("clean", "test")
}

$docker = (Get-Command docker -ErrorAction Stop).Source

$previousErrorActionPreference = $ErrorActionPreference
$ErrorActionPreference = "Continue"
& $docker info *> $null
$dockerInfoExitCode = $LASTEXITCODE
$ErrorActionPreference = $previousErrorActionPreference

if ($dockerInfoExitCode -ne 0) {
    throw "O Docker Engine não está acessível. Inicie o Docker Desktop e volte a executar o comando."
}

Write-Host "Maven 3.9.11 / Java 21 (Docker)" -ForegroundColor Cyan
Write-Host "Projeto: $repositoryRoot"
Write-Host "Goals:   $($MavenArguments -join ' ')"

$dockerArguments = @(
    "run",
    "--rm",
    "--volume", "${repositoryRoot}:/workspace",
    "--volume", "ltft-maven-cache:/root/.m2",
    "--workdir", "/workspace",
    "maven:3.9.11-eclipse-temurin-21",
    "mvn",
    "--batch-mode"
) + $MavenArguments

$mavenExitCode = 125
for ($attempt = 1; $attempt -le 3; $attempt++) {
    if ($attempt -gt 1) {
        Write-Host "A repetir o arranque do Maven Docker ($attempt/3)..." -ForegroundColor Yellow
    }
    & $docker @dockerArguments
    $mavenExitCode = $LASTEXITCODE
    if ($mavenExitCode -eq 0) { break }
    if ($mavenExitCode -ne 125) { break }

    $previousErrorActionPreference = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    & $docker info *> $null
    $engineStillAvailable = $LASTEXITCODE -eq 0
    $ErrorActionPreference = $previousErrorActionPreference
    if (-not $engineStillAvailable) {
        throw "O Docker Desktop deixou de responder durante o arranque do Maven. Reinicie o Docker Desktop e repita o comando."
    }
    if ($attempt -lt 3) { Start-Sleep -Seconds 5 }
}

if ($mavenExitCode -ne 0) {
    throw "O Maven terminou com o código $mavenExitCode."
}

Write-Host "Maven concluído com sucesso." -ForegroundColor Green
