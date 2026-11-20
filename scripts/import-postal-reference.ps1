[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)]
    [ValidateSet('isolated','work')]
    [string]$Target
)
$ErrorActionPreference='Stop'
$container = if ($Target -eq 'isolated') { 'gls-management-platform-test-catalog-postgres-1' } else { 'gls-management-platform-catalog-postgres-1' }
$expectedProject = if ($Target -eq 'isolated') { 'gls-management-platform-test' } else { 'gls-management-platform' }
$info = (& docker inspect $container | ConvertFrom-Json)[0]
if ($LASTEXITCODE -ne 0 -or -not $info.State.Running -or $info.Config.Labels.'com.docker.compose.project' -ne $expectedProject -or $info.Config.Labels.'com.docker.compose.service' -ne 'catalog-postgres') { throw 'Base de destino não corresponde ao ambiente indicado.' }
if ($Target -eq 'isolated' -and -not ($info.HostConfig.Tmpfs.PSObject.Properties.Name -contains '/var/lib/postgresql/data')) { throw 'A base de teste não usa armazenamento temporário.' }
$taskTemp = Join-Path ([IO.Path]::GetTempPath()) ('ltft-postal-import-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $taskTemp | Out-Null
try {
    $records = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($country in @('PT','ES')) {
        $archive=Join-Path $taskTemp ($country+'.zip')
        Invoke-WebRequest -Uri ('https://download.geonames.org/export/zip/'+$country+'.zip') -OutFile $archive
        $expanded=Join-Path $taskTemp $country
        Expand-Archive -LiteralPath $archive -DestinationPath $expanded
        $path=Join-Path $expanded ($country+'.txt')
        foreach ($line in [IO.File]::ReadLines($path)) {
            $fields=$line.Split("`t")
            if ($fields.Length -lt 2 -or $fields[0] -ne $country) { continue }
            $code=$fields[1]
            if ($country -eq 'PT' -and $code -cmatch '^[1-9][0-9]{3}-[0-9]{3}$') {
                $region=if ($code.StartsWith('9')) {'ISLANDS'} else {'CONTINENTAL'}
            } elseif ($country -eq 'ES' -and $code -cmatch '^(0[1-9]|[1-4][0-9]|5[0-2])[0-9]{3}$') {
                $region=if ($code.Substring(0,2) -in @('07','35','38','51','52')) {'EXTRAMARITIME'} else {'CONTINENTAL'}
            } else { continue }
            [void]$records.Add(($country+"`t"+$code+"`t"+$region+"`tGeoNames"))
        }
    }
    $pt=@($records.Where({$_.StartsWith("PT`t")})).Count
    $es=@($records.Where({$_.StartsWith("ES`t")})).Count
    if ($pt -lt 100000 -or $es -lt 5000) { throw "Ficheiros incompletos; nenhuma alteração efetuada (PT=$pt ES=$es)." }
    $process=[Diagnostics.Process]::new()
    $process.StartInfo.FileName='docker'
    foreach($arg in @('exec','-i',$container,'psql','-U','catalog','-d','catalog','-v','ON_ERROR_STOP=1','-q')) { [void]$process.StartInfo.ArgumentList.Add($arg) }
    $process.StartInfo.UseShellExecute=$false
    $process.StartInfo.RedirectStandardInput=$true
    $process.StartInfo.RedirectStandardError=$true
    if (-not $process.Start()) { throw 'Não foi possível iniciar a importação.' }
    $writer=$process.StandardInput
    $writer.WriteLine('BEGIN; CREATE TEMP TABLE postal_reference_staging (country varchar(2), postal_code varchar(8), region varchar(24), source varchar(80), PRIMARY KEY(country,postal_code)) ON COMMIT DROP;')
    $writer.WriteLine('COPY postal_reference_staging(country,postal_code,region,source) FROM STDIN;')
    foreach ($record in $records) { $writer.WriteLine($record) }
    $writer.WriteLine('\.')
    $writer.WriteLine("DELETE FROM postal_code_reference WHERE source='GeoNames'; INSERT INTO postal_code_reference(country,postal_code,region,source) SELECT country,postal_code,region,source FROM postal_reference_staging ON CONFLICT (country,postal_code) DO NOTHING; COMMIT;")
    $writer.Close()
    $stderr=$process.StandardError.ReadToEnd()
    $process.WaitForExit()
    if ($process.ExitCode -ne 0) { throw ('Importação revertida: '+$stderr) }
    Write-Output "Importados $pt códigos portugueses e $es espanhóis em $Target. Os serviços e zonas não foram alterados."
} finally {
    if ((Test-Path -LiteralPath $taskTemp) -and $taskTemp.StartsWith([IO.Path]::GetTempPath(),[StringComparison]::OrdinalIgnoreCase) -and ([IO.Path]::GetFileName($taskTemp) -match '^ltft-postal-import-[0-9a-f]{32}$')) {
        Remove-Item -LiteralPath $taskTemp -Recurse -Force
    }
}
