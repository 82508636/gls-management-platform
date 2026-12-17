param(
    [Parameter(Mandatory=$true)][ValidateSet('SelfTest','Rehearsal')][string]$Mode,
    [string]$CatalogBackup,
    [string]$PricingBackup,
    [ValidateRange(1,256)][int]$MaxArchiveMiB=64
)

# Offline rehearsal only. No application or working database is contacted.
# Rehearsal reads encrypted DPAPI backups, not their live sources. PostgreSQL
# and Java processes use an isolated network namespace and volatile storage.
$ErrorActionPreference='Stop'
if (-not $IsWindows) { throw 'É necessário Windows com PowerShell 7.' }
Add-Type -AssemblyName System.Security.Cryptography.ProtectedData

Add-Type -TypeDefinition @'
using System;
using System.IO;
using System.Diagnostics;
using System.Threading;
using System.Threading.Tasks;
public static class LtftRehearsalProcess {
  static Process Start(string exe,string[] args,bool input) {
    var psi=new ProcessStartInfo(exe) { UseShellExecute=false, CreateNoWindow=true,
      RedirectStandardOutput=true, RedirectStandardError=true, RedirectStandardInput=input };
    foreach(var a in args) psi.ArgumentList.Add(a);
    var p=new Process { StartInfo=psi }; if(!p.Start()) throw new Exception("Falha ao iniciar processo isolado."); return p;
  }
  public static byte[] Capture(string exe,string[] args,int limit,int seconds) => CaptureAsync(exe,args,limit,seconds).GetAwaiter().GetResult();
  static async Task<byte[]> CaptureAsync(string exe,string[] args,int limit,int seconds) {
    using var p=Start(exe,args,false); using var c=new CancellationTokenSource(TimeSpan.FromSeconds(seconds));
    try { var error=p.StandardError.BaseStream.CopyToAsync(Stream.Null,c.Token); using var output=new MemoryStream(); var buffer=new byte[65536];
      try { int n; while((n=await p.StandardOutput.BaseStream.ReadAsync(buffer.AsMemory(),c.Token))!=0) {
          if(output.Length+n>limit) throw new Exception("Limite de memória excedido."); await output.WriteAsync(buffer.AsMemory(0,n),c.Token);
        } await p.WaitForExitAsync(c.Token); await error;
        if(p.ExitCode!=0) throw new Exception("Comando isolado falhou; nenhum dado será apresentado."); return output.ToArray();
      } finally { Array.Clear(buffer,0,buffer.Length); if(output.TryGetBuffer(out var s)&&s.Array!=null) Array.Clear(s.Array,0,s.Array.Length); }
    } catch { try { if(!p.HasExited) p.Kill(true); } catch {} throw; }
  }
  public static void Feed(string exe,string[] args,byte[] data,int seconds) => FeedAsync(exe,args,data,seconds).GetAwaiter().GetResult();
  static async Task FeedAsync(string exe,string[] args,byte[] data,int seconds) {
    using var p=Start(exe,args,true); using var c=new CancellationTokenSource(TimeSpan.FromSeconds(seconds));
    try { var o=p.StandardOutput.BaseStream.CopyToAsync(Stream.Null,c.Token); var e=p.StandardError.BaseStream.CopyToAsync(Stream.Null,c.Token);
      await p.StandardInput.BaseStream.WriteAsync(data.AsMemory(),c.Token); p.StandardInput.Close(); await p.WaitForExitAsync(c.Token); await Task.WhenAll(o,e);
      if(p.ExitCode!=0) throw new Exception("Restauro ou preparação isolada falhou; nenhum dado será apresentado.");
    } catch { try { if(!p.HasExited) p.Kill(true); } catch {} throw; }
  }
}
'@

$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$docker=(Get-Command docker -CommandType Application -ErrorAction Stop | Select-Object -First 1).Source
$limit=$MaxArchiveMiB*1024*1024
$suffix=[Guid]::NewGuid().ToString('N')
$pg='ltft-supplier-rehearsal-'+$suffix
$supplierJar=Join-Path $root 'services/supplier-service/target/supplier-service-0.0.1-SNAPSHOT.jar'
$migratorDir=Join-Path $root 'tools/pricing-data-migrator/target'
$runner=Join-Path $root 'tools/pricing-data-migrator/rehearsal/FlywayRunner.java'
$work=Join-Path $root 'work'
$supplierTables=@('supplier_categories','suppliers','supplier_addresses','supplier_certificates','supplier_certificate_history',
 'supplier_invoices','supplier_payments','supplier_payment_allocations','supplier_documents','supplier_edit_history')
$started=$false

function Invoke-Docker([string[]]$Args,[int]$Limit=1048576,[int]$Timeout=180) {
    return ,([LtftRehearsalProcess]::Capture($docker,$Args,$Limit,$Timeout))
}
function Invoke-DockerText([string[]]$Args,[int]$Timeout=180) {
    $bytes=Invoke-Docker $Args 1048576 $Timeout
    try { return [Text.Encoding]::UTF8.GetString($bytes).Trim() } finally { [Array]::Clear($bytes,0,$bytes.Length) }
}
function Feed-Docker([string[]]$Args,[byte[]]$Bytes,[int]$Timeout=300) {
    [LtftRehearsalProcess]::Feed($docker,$Args,$Bytes,$Timeout)
}
function Sql([string]$Db,[string]$Query) {
    if ($Db -notin @('catalog_rehearsal','pricing_rehearsal','supplier_rehearsal')) { throw 'Base descartável inválida.' }
    return Invoke-DockerText @('exec',$pg,'psql','-X','-q','-U','postgres','-d',$Db,'-v','ON_ERROR_STOP=1','-Atc',$Query)
}
function Feed-Sql([string]$Db,[byte[]]$Bytes) {
    Feed-Docker @('exec','-i',$pg,'psql','-X','-q','-U','postgres','-d',$Db,'-v','ON_ERROR_STOP=1') $Bytes
}
function Check-SourceFiles {
    foreach($path in @($supplierJar,$runner,(Join-Path $migratorDir 'pricing-data-migrator-0.0.1-SNAPSHOT.jar'),(Join-Path $migratorDir 'dependency/postgresql-42.7.7.jar'))) {
        if (-not [IO.File]::Exists($path)) { throw 'Faltam artefactos locais necessários; construa os serviços antes do ensaio.' }
    }
    foreach($source in Get-ChildItem (Join-Path $root 'tools/pricing-data-migrator/src/main/java') -Recurse -Filter '*.java') {
        if ($source.LastWriteTimeUtc -gt (Get-Item (Join-Path $migratorDir 'pricing-data-migrator-0.0.1-SNAPSHOT.jar')).LastWriteTimeUtc) {
            throw 'O migrador compilado é anterior ao código; reconstrua antes do ensaio.'
        }
    }
    [void](Invoke-DockerText @('image','inspect','postgres:16-alpine'))
    [void](Invoke-DockerText @('image','inspect','maven:3.9.11-eclipse-temurin-21'))
    [void](Invoke-DockerText @('image','inspect','eclipse-temurin:21-jre'))
}
function Read-Backup([string]$Kind,[string]$Name) {
    if ($Name -notmatch "^$Kind-[0-9]{8}T[0-9]{6}Z-[a-f0-9]{32}\.dpapi$") { throw 'Nome de cópia inválido.' }
    $dir=Join-Path $work "protected-$Kind-backups"
    foreach($path in @($work,$dir)) {
        $item=Get-Item -LiteralPath $path -Force
        if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'A pasta da cópia não pode ser uma ligação.' }
    }
    $path=Join-Path $dir $Name
    $info=Get-Item -LiteralPath $path -Force
    if ($info.PSIsContainer -or ($info.Attributes -band [IO.FileAttributes]::ReparsePoint) -or $info.Length -gt ($limit+1048576)) { throw 'Cópia inválida ou demasiado grande.' }
    $cipher=[IO.File]::ReadAllBytes($path)
    try {
        $entropy=[Text.Encoding]::UTF8.GetBytes("LTFT:$Kind-backup:DPAPI:1")
        $data=[Security.Cryptography.ProtectedData]::Unprotect($cipher,$entropy,[Security.Cryptography.DataProtectionScope]::CurrentUser)
        if ($data.Length -gt $limit) { [Array]::Clear($data,0,$data.Length); throw 'Cópia demasiado grande.' }
        return ,$data
    } finally { [Array]::Clear($cipher,0,$cipher.Length) }
}
function Start-Database {
    [void](Invoke-DockerText @('run','--pull=never','-d','--rm','--name',$pg,'--network','none','--log-driver','none',
      '--memory','768m','--cpus','0.75','--tmpfs','/var/lib/postgresql/data:rw,size=512m','--tmpfs','/tmp:rw,size=64m',
      '-e','POSTGRES_HOST_AUTH_METHOD=trust','postgres:16-alpine','-c','shared_buffers=24MB','-c','max_connections=30') 180)
    $script:started=$true
    $v=(Invoke-DockerText @('inspect',$pg) | ConvertFrom-Json)[0]
    if ($v.HostConfig.NetworkMode -ne 'none' -or $v.HostConfig.LogConfig.Type -ne 'none' -or
        -not $v.HostConfig.Tmpfs.'/var/lib/postgresql/data' -or -not $v.HostConfig.Tmpfs.'/tmp' -or
        $v.Mounts.Count -ne 0 -or $v.HostConfig.PortBindings.Count -ne 0) { throw 'Isolamento de PostgreSQL não confirmado.' }
    $until=[DateTime]::UtcNow.AddMinutes(4); $ready=$false
    while([DateTime]::UtcNow -lt $until) {
        try { [void](Invoke-DockerText @('exec',$pg,'pg_isready','-h','127.0.0.1','-U','postgres') 10); $ready=$true; break }
        catch { Start-Sleep -Seconds 2 }
    }
    if (-not $ready) { throw 'PostgreSQL descartável indisponível.' }
    foreach($db in @('catalog_rehearsal','pricing_rehearsal','supplier_rehearsal')) {
        [void](Invoke-DockerText @('exec',$pg,'createdb','-U','postgres',$db))
    }
}
function Restore([string]$Db,[byte[]]$Data) {
    Feed-Docker @('exec','-i',$pg,'pg_restore','-U','postgres','-d',$Db,'--exit-on-error','--no-owner','--no-privileges') $Data
}
function Flyway([string]$Db,[string]$Service) {
    if ($Service -notin @('supplier-service','pricing-service')) { throw 'Migrações inválidas.' }
    $migrations=Join-Path $root "services/$Service/src/main/resources/db/migration"
    $command='cd /tmp && jar xf /app.jar BOOT-INF/lib && java -Xmx192m -XX:ActiveProcessorCount=2 --class-path "/tmp/BOOT-INF/lib/*" /runner/FlywayRunner.java'
    [void](Invoke-DockerText @('run','--pull=never','--rm','--network',"container:$pg",'--log-driver','none',
       '--memory','320m','--cpus','0.75','--tmpfs','/tmp:rw,size=256m',
       '--mount',"type=bind,source=$supplierJar,target=/app.jar,readonly",
       '--mount',"type=bind,source=$runner,target=/runner/FlywayRunner.java,readonly",
       '--mount',"type=bind,source=$migrations,target=/migrations,readonly",
       '-e',"LTFT_REHEARSAL_DATABASE=$Db",'maven:3.9.11-eclipse-temurin-21','sh','-c',$command) 300)
}
function Digest([string]$Db,[string]$Table) {
    if ($Table -notin ($supplierTables+@('additional_fees','request_operations'))) { throw 'Tabela inválida.' }
    $q="BEGIN READ ONLY; SET LOCAL statement_timeout='120s'; SET LOCAL work_mem='4MB'; WITH rows AS MATERIALIZED (SELECT encode(sha256(convert_to(row_to_json(t)::text,'UTF8')),'hex') h FROM $Table t LIMIT 100001) SELECT count(*)::text || ':' || encode(sha256(convert_to(coalesce(string_agg(h,'' ORDER BY h),''),'UTF8')),'hex') FROM rows; COMMIT;"
    $value=Sql $Db $q
    if ($value -notmatch '^[0-9]+:[a-f0-9]{64}$' -or [long]($value -split ':')[0] -gt 100000) { throw 'Comparação excede limite seguro.' }
    return $value
}
function Invoke-Migrator([string]$Class,[string]$Expected) {
    if ($Class -notin @('SupplierAndFeeMigrator','SupplierPartialRecovery')) { throw 'Operação do migrador inválida.' }
    $flags=@('LTFT_SOURCE_WRITES_STOPPED=true','LTFT_DESTINATION_WRITES_STOPPED=true',
      'LTFT_LEGACY_LEDGER_TRANSFER=EXPIRED_RESERVATIONS','LTFT_ACK_PSEUDONYMIZED_LEDGER=true','LTFT_ACK_SERVICE_CLOCKS_SYNCED=true',
      'LTFT_SOURCE_JDBC_URL=jdbc:postgresql://127.0.0.1:5432/catalog_rehearsal','LTFT_SOURCE_USER=postgres','LTFT_SOURCE_PASSWORD=isolated',
      'LTFT_SUPPLIER_JDBC_URL=jdbc:postgresql://127.0.0.1:5432/supplier_rehearsal','LTFT_SUPPLIER_USER=postgres','LTFT_SUPPLIER_PASSWORD=isolated',
      'LTFT_PRICING_JDBC_URL=jdbc:postgresql://127.0.0.1:5432/pricing_rehearsal','LTFT_PRICING_USER=postgres','LTFT_PRICING_PASSWORD=isolated')
    $args=@('run','--pull=never','--rm','--network',"container:$pg",'--log-driver','none','--memory','320m','--cpus','0.75',
       '--tmpfs','/tmp:rw,size=64m','--mount',"type=bind,source=$migratorDir,target=/migrator,readonly")
    foreach($flag in $flags) { $args+=@('-e',$flag) }
    $args+=@('eclipse-temurin:21-jre','java','-Xmx192m','-XX:ActiveProcessorCount=2','-cp',
      '/migrator/pricing-data-migrator-0.0.1-SNAPSHOT.jar:/migrator/dependency/*',"pt.glsmanagement.migration.$Class")
    $output=Invoke-DockerText $args 300
    if (-not $output.Contains($Expected)) { throw 'Migrador não confirmou a operação.' }
}
try {
    if ($Mode -eq 'SelfTest' -and ($CatalogBackup -or $PricingBackup)) { throw 'O autoteste não aceita cópias de trabalho.' }
    if ($Mode -eq 'Rehearsal' -and (-not $CatalogBackup -or -not $PricingBackup)) { throw 'Indique ambas as cópias protegidas.' }
    Check-SourceFiles
    Start-Database
    if ($Mode -eq 'SelfTest') {
        Flyway 'catalog_rehearsal' 'supplier-service'
        Flyway 'pricing_rehearsal' 'pricing-service'
        $fee=[IO.File]::ReadAllBytes((Join-Path $root 'services/catalog-service/src/main/resources/db/migration/V2__additional_fees.sql'))
        try { Feed-Sql 'catalog_rehearsal' $fee } finally { [Array]::Clear($fee,0,$fee.Length) }
        $fixture=[IO.File]::ReadAllBytes((Join-Path $root 'tools/pricing-data-migrator/testdata/supplier-fee-fixture.sql'))
        try { Feed-Sql 'catalog_rehearsal' $fixture } finally { [Array]::Clear($fixture,0,$fixture.Length) }
        [void](Sql 'catalog_rehearsal' "insert into request_operations(owner_id,operation_key,fingerprint,permissions,state,created_at,response_body) values ('fixture-owner','fixture-key','fixture-fingerprint','fixture-permissions','COMPLETE','2020-01-01',decode('010203','hex'))")
        [void](Sql 'pricing_rehearsal' "insert into request_operations(owner_id,operation_key,fingerprint,permissions,state,created_at) values ('pricing-owner','pricing-key','existing','existing','UNKNOWN','2020-01-01')")
    } else {
        $data=Read-Backup 'catalog' $CatalogBackup
        try { Restore 'catalog_rehearsal' $data } finally { [Array]::Clear($data,0,$data.Length) }
        $data=Read-Backup 'pricing' $PricingBackup
        try { Restore 'pricing_rehearsal' $data } finally { [Array]::Clear($data,0,$data.Length) }
    }
    Flyway 'supplier_rehearsal' 'supplier-service'
    $baseline=@{}
    foreach($table in ($supplierTables+@('additional_fees','request_operations'))) { $baseline[$table]=Digest 'catalog_rehearsal' $table }
    [void](Sql 'pricing_rehearsal' 'CREATE TABLE rehearsal_pricing_ledger_before AS SELECT * FROM request_operations')
    $pricingBefore=[long](Sql 'pricing_rehearsal' 'SELECT count(*) FROM request_operations')
    Invoke-Migrator 'SupplierAndFeeMigrator' 'MIGRATION_COPIED_AND_VERIFIED'
    # Recovery on the already committed copy must re-verify schemas, histories,
    # triggers, sequences and ledgers without writing or creating duplicates.
    Invoke-Migrator 'SupplierPartialRecovery' 'RECOVERY_VERIFIED'
    foreach($table in $supplierTables) {
        if ($baseline[$table] -cne (Digest 'catalog_rehearsal' $table) -or $baseline[$table] -cne (Digest 'supplier_rehearsal' $table)) { throw 'Reconciliação de fornecedores falhou.' }
    }
    if ($baseline.additional_fees -cne (Digest 'catalog_rehearsal' 'additional_fees') -or $baseline.additional_fees -cne (Digest 'pricing_rehearsal' 'additional_fees')) { throw 'Reconciliação de taxas falhou.' }
    if ($baseline.request_operations -cne (Digest 'catalog_rehearsal' 'request_operations')) { throw 'Origem de reservas alterada.' }
    foreach($sequence in @('supplier_code_seq','supplier_edit_history_id_seq')) {
        $q="SELECT last_value::text || ':' || is_called::text FROM $sequence"
        if ((Sql 'catalog_rehearsal' $q) -cne (Sql 'supplier_rehearsal' $q)) { throw 'Sequência de fornecedores diverge.' }
    }
    $preserved=Sql 'pricing_rehearsal' 'SELECT count(*) FROM (SELECT * FROM rehearsal_pricing_ledger_before EXCEPT ALL SELECT * FROM request_operations) missing'
    if ($preserved -ne '0') { throw 'Reservas anteriores de preços foram alteradas.' }
    $sourceReservations=[long](Sql 'catalog_rehearsal' 'SELECT count(*) FROM request_operations')
    if ([long](Sql 'supplier_rehearsal' 'SELECT count(*) FROM request_operations') -ne $sourceReservations -or
        [long](Sql 'pricing_rehearsal' 'SELECT count(*) FROM request_operations') -ne ($pricingBefore+$sourceReservations)) { throw 'Contagens de reservas divergentes.' }
    Write-Output 'PASS: esquema Flyway, migração e reconciliação nas cópias descartáveis; reservas anteriores de preços preservadas.'
    if ($Mode -eq 'Rehearsal') { Write-Output 'Resultado limitado às cópias indicadas; não autoriza corte, não prova estado atual nem relógios dos serviços.' }
} catch {
    # Docker/JDBC errors may contain private data. Never print their contents.
    Write-Error 'Ensaio isolado falhou. Não foi autorizado nenhum corte; não foram apresentados dados das bases.'
    exit 1
} finally {
    if ($started -and $pg -match '^ltft-supplier-rehearsal-[a-f0-9]{32}$') {
        try { [void](Invoke-DockerText @('stop','-t','10',$pg) 45) } catch { Write-Warning 'Não foi possível parar o contentor descartável; confirme o estado do Docker.' }
    }
}
