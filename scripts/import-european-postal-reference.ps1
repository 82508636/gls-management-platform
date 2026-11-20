[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][ValidateSet('isolated','work')][string]$Target,
    [Parameter(Mandatory=$true)][string[]]$Countries
)
# Reference only, not a GLS delivery coverage import. PT/ES remain in their
# existing table and are deliberately excluded to protect existing data.
$ErrorActionPreference='Stop'
$allowed = @('AL','AT','BA','BE','BG','CH','CY','CZ','DE','DK','EE','FI','FO','FR','GB','GR','HR','HU','IE','IT','LT','LU','LV','ME','MK','MT','NL','NO','PL','RO','RS','SE','SI','SK','TR')
$requested = @($Countries | ForEach-Object { $_.Trim().ToUpperInvariant() } | Select-Object -Unique)
if ($requested.Count -eq 0 -or @($requested | Where-Object { $_ -notin $allowed }).Count -ne 0) { throw 'Lista de países inválida; PT e ES não são alterados por este importador.' }
$container=if ($Target -eq 'isolated') {'gls-management-platform-test-catalog-postgres-1'} else {'gls-management-platform-catalog-postgres-1'}
$project=if ($Target -eq 'isolated') {'gls-management-platform-test'} else {'gls-management-platform'}
$info=(& docker inspect $container | ConvertFrom-Json)[0]
if ($LASTEXITCODE -ne 0 -or -not $info.State.Running -or $info.Config.Labels.'com.docker.compose.project' -ne $project -or $info.Config.Labels.'com.docker.compose.service' -ne 'catalog-postgres') { throw 'Base de destino não corresponde ao ambiente indicado.' }
if ($Target -eq 'isolated' -and -not ($info.HostConfig.Tmpfs.PSObject.Properties.Name -contains '/var/lib/postgresql/data')) { throw 'A base de teste não usa armazenamento temporário.' }
$taskTemp=Join-Path ([IO.Path]::GetTempPath()) ('ltft-europe-postal-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $taskTemp | Out-Null
$failed=[System.Collections.Generic.List[string]]::new()
try {
 foreach($country in $requested) {
  try {
   $url='https://download.geonames.org/export/zip/'+$country+'.zip'
   $archive=Join-Path $taskTemp ($country+'.zip')
   Invoke-WebRequest -Uri $url -OutFile $archive -TimeoutSec 120
   $expanded=Join-Path $taskTemp $country
   Expand-Archive -LiteralPath $archive -DestinationPath $expanded
   $path=Join-Path $expanded ($country+'.txt')
   $codes=[System.Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
   foreach($line in [IO.File]::ReadLines($path)) {
    $fields=$line.Split("`t")
    if($fields.Length -lt 2 -or $fields[0] -ne $country) {continue}
    $code=$fields[1].Trim().ToUpperInvariant()
    if($code -cmatch '^[A-Z0-9][A-Z0-9 -]{0,23}$') {[void]$codes.Add($code)}
   }
   if($codes.Count -eq 0) {throw 'Ficheiro sem códigos utilizáveis; dados anteriores preservados.'}
   $process=[Diagnostics.Process]::new()
   $process.StartInfo.FileName='docker'
   foreach($arg in @('exec','-i',$container,'psql','-U','catalog','-d','catalog','-v','ON_ERROR_STOP=1','-q')) {[void]$process.StartInfo.ArgumentList.Add($arg)}
   $process.StartInfo.UseShellExecute=$false; $process.StartInfo.RedirectStandardInput=$true; $process.StartInfo.RedirectStandardError=$true
   if(-not $process.Start()) {throw 'Não foi possível iniciar o psql.'}
   $writer=$process.StandardInput
   $writer.WriteLine('BEGIN; CREATE TEMP TABLE europe_postal_staging (postal_code varchar(24) PRIMARY KEY) ON COMMIT DROP;')
   $writer.WriteLine('COPY europe_postal_staging(postal_code) FROM STDIN;')
   foreach($code in $codes) {$writer.WriteLine($code)}
   $writer.WriteLine('\.')
   # Country and URL are derived exclusively from the validated allowlist.
   $writer.WriteLine("DELETE FROM european_postal_reference WHERE country='$country' AND source='GeoNames'; INSERT INTO european_postal_reference(country,postal_code,source,source_url) SELECT '$country',postal_code,'GeoNames','$url' FROM europe_postal_staging ON CONFLICT(country,postal_code) DO NOTHING; COMMIT;")
   $writer.Close(); $stderr=$process.StandardError.ReadToEnd(); $process.WaitForExit()
   if($process.ExitCode -ne 0) {throw ('Importação revertida: '+$stderr)}
   Write-Output "REFERÊNCIA $country : $($codes.Count) códigos, cobertura GLS não verificada."
  } catch { $failed.Add($country); Write-Warning "$country : $($_.Exception.Message)" }
 }
} finally {
 if ((Test-Path -LiteralPath $taskTemp) -and $taskTemp.StartsWith([IO.Path]::GetTempPath(),[StringComparison]::OrdinalIgnoreCase) -and ([IO.Path]::GetFileName($taskTemp) -match '^ltft-europe-postal-[0-9a-f]{32}$')) {Remove-Item -LiteralPath $taskTemp -Recurse -Force}
}
if($failed.Count -gt 0) { throw ('Países não importados: '+($failed -join ', ')) }
