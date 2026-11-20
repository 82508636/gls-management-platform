[CmdletBinding()]
param([Parameter(ValueFromRemainingArguments=$true)][string[]]$ComposeArguments)
$ErrorActionPreference = 'Stop'
$workspaceRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Set-Location -LiteralPath $workspaceRoot
$docker = (Get-Command docker -ErrorAction Stop).Source
$workProject = @('compose','-p','gls-management-platform','-f','compose.yaml','-f','compose.dev.yaml')
$testProject = @('compose','-p','gls-management-platform-test','-f','compose.yaml','-f','compose.test.yaml')
if ($ComposeArguments.Count -gt 0 -and $ComposeArguments[0] -in @('up','start','run')) {
    $running = @(& $docker @workProject ps --status running --services | Where-Object { $_ })
    if ($LASTEXITCODE -ne 0) { throw 'Não foi possível verificar o ambiente de trabalho; arranque de testes bloqueado.' }
    $dataServices = @('pickup-postgres','customer-postgres','workforce-postgres','identity-postgres','catalog-postgres','pricing-postgres','shipment-postgres','redis')
    $activeApplications = @($running | Where-Object { $_ -notin $dataServices })
    if ($activeApplications.Count -gt 0) { throw 'A aplicação de trabalho está ligada. Use scripts/run-isolated-stack.ps1 para planear a pausa controlada e evitar sobrecarga.' }
    $runningIds = @(& $docker ps --quiet | Where-Object { $_ })
    if ($LASTEXITCODE -ne 0) { throw 'Não foi possível verificar os restantes contentores; arranque de testes bloqueado.' }
    foreach ($containerId in $runningIds) {
        $labelsJson = & $docker inspect --format '{{json .Config.Labels}}' $containerId
        if ($LASTEXITCODE -ne 0) { throw 'Não foi possível identificar um contentor em execução.' }
        $labels = $labelsJson | ConvertFrom-Json
        if ($labels.'com.docker.compose.project' -notin @('gls-management-platform','gls-management-platform-test')) { throw 'Existem outros contentores em execução; arranque de testes bloqueado para os proteger.' }
    }
}
& $docker @testProject @ComposeArguments
exit $LASTEXITCODE
