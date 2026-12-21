[CmdletBinding()]
param()
$ErrorActionPreference='Stop'
$root=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$path=Join-Path $root '.env'
if(-not (Test-Path -LiteralPath $path -PathType Leaf)){throw 'O ficheiro .env local não existe.'}
if((Get-Item -LiteralPath $path -Force).Attributes -band [IO.FileAttributes]::ReparsePoint){throw 'O ficheiro .env não pode ser um link.'}
$content=[IO.File]::ReadAllText($path)
$matches=[regex]::Matches($content,'(?m)^\s*SUPPLIER_POSTGRES_PASSWORD\s*=([^\r\n]*)')
if($matches.Count -gt 1){throw 'Há mais do que uma password de fornecedores no .env; não foi alterado.'}
if($matches.Count -eq 1){if([string]::IsNullOrWhiteSpace($matches[0].Groups[1].Value)){throw 'A password existente está vazia; não foi alterada.'};Write-Output 'A configuração de fornecedores já existe e foi preservada.';return}
docker info *> $null
if($LASTEXITCODE -ne 0){throw 'O Docker tem de estar disponível para verificar o destino.'}
$volumes=@(docker volume ls --format '{{.Name}}')
if($LASTEXITCODE -ne 0 -or $volumes -contains 'gls-management-platform_supplier-postgres-data'){throw 'Já existe um volume de fornecedores ou não foi possível verificá-lo; não gerar outra password.'}
$containers=@(docker ps -a --format '{{.Names}}')
if($LASTEXITCODE -ne 0 -or $containers -contains 'gls-management-platform-supplier-postgres-1'){throw 'Já existe uma base de fornecedores ou não foi possível verificá-la; não gerar outra password.'}
$bytes=New-Object byte[] 32
$rng=[Security.Cryptography.RandomNumberGenerator]::Create()
try {$rng.GetBytes($bytes);$secret=([BitConverter]::ToString($bytes)).Replace('-','').ToLowerInvariant();[IO.File]::AppendAllText($path,"`nSUPPLIER_POSTGRES_PASSWORD=$secret`n",[Text.UTF8Encoding]::new($false))}
finally {$rng.Dispose();[Array]::Clear($bytes,0,$bytes.Length);$secret=$null}
Write-Output 'Password local exclusiva preparada; valor não apresentado.'
