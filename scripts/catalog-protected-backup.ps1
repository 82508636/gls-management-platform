param(
    [Parameter(Mandatory=$true)][ValidateSet('Export','Verify','SelfTest')][string]$Mode,
    [ValidateSet('catalog','pricing','shipment','supplier')][string]$Database='catalog',
    [string]$BackupFile,
    [switch]$ConfirmStoppedWriters,
    [switch]$CompareSource,
    [ValidateRange(1,256)][int]$MaxArchiveMiB = 64
)

# One PostgreSQL custom archive, protected with Windows DPAPI CurrentUser.
# This script never changes the source and never switches application traffic.
# The operator must stop writers and retain the same Windows profile/key backup.
$ErrorActionPreference = 'Stop'
if (-not $IsWindows) { throw 'Esta ferramenta requer Windows e PowerShell 7.' }
Add-Type -AssemblyName System.Security.Cryptography.ProtectedData

Add-Type -TypeDefinition @'
using System;
using System.IO;
using System.Diagnostics;
using System.Threading;
using System.Threading.Tasks;
public static class LtftBackupProcess {
  static Process Start(string exe, string[] args, bool input) {
    var start = new ProcessStartInfo(exe) { UseShellExecute=false, CreateNoWindow=true,
      RedirectStandardOutput=true, RedirectStandardError=true, RedirectStandardInput=input };
    foreach (var arg in args) start.ArgumentList.Add(arg);
    var p = new Process { StartInfo=start };
    if (!p.Start()) throw new Exception("Não foi possível iniciar o processo.");
    return p;
  }
  public static byte[] Capture(string exe, string[] args, int limit, int timeoutSeconds) {
    return CaptureAsync(exe,args,limit,timeoutSeconds).GetAwaiter().GetResult();
  }
  public static string Digest(string exe, string[] args, long limit, int timeoutSeconds) {
    return DigestAsync(exe,args,limit,timeoutSeconds).GetAwaiter().GetResult();
  }
  static async Task<string> DigestAsync(string exe,string[] args,long limit,int timeoutSeconds) {
    using var p=Start(exe,args,false); using var cancel=new CancellationTokenSource(TimeSpan.FromSeconds(timeoutSeconds));
    using var hash=System.Security.Cryptography.IncrementalHash.CreateHash(System.Security.Cryptography.HashAlgorithmName.SHA256);
    byte[] buffer=new byte[65536]; long total=0;
    try {
      var err=p.StandardError.BaseStream.CopyToAsync(Stream.Null,cancel.Token); int n;
      while((n=await p.StandardOutput.BaseStream.ReadAsync(buffer.AsMemory(),cancel.Token))!=0) {
        total+=n; if(total>limit) throw new Exception("Tabela excede o limite seguro de comparação.");
        hash.AppendData(buffer,0,n);
      }
      await p.WaitForExitAsync(cancel.Token); await err;
      if(p.ExitCode!=0) throw new Exception("A comparação em fluxo falhou.");
      return Convert.ToHexString(hash.GetHashAndReset()).ToLowerInvariant();
    } catch { try { if(!p.HasExited) p.Kill(true); } catch {} throw; }
    finally { Array.Clear(buffer,0,buffer.Length); }
  }
  static async Task<byte[]> CaptureAsync(string exe,string[] args,int limit,int timeoutSeconds) {
    using var p=Start(exe,args,false); using var cancel=new CancellationTokenSource(TimeSpan.FromSeconds(timeoutSeconds));
    try {
      var err=p.StandardError.BaseStream.CopyToAsync(Stream.Null,cancel.Token);
      using var output=new MemoryStream(); byte[] buffer=new byte[65536]; int n;
      try {
        while ((n=await p.StandardOutput.BaseStream.ReadAsync(buffer.AsMemory(),cancel.Token))!=0) {
          if (output.Length+n>limit) throw new Exception("O arquivo excedeu o limite de memória configurado.");
          await output.WriteAsync(buffer.AsMemory(0,n),cancel.Token);
        }
        await p.WaitForExitAsync(cancel.Token); await err;
        if (p.ExitCode!=0) throw new Exception("O comando de exportação ou verificação falhou.");
        return output.ToArray();
      } finally {
        Array.Clear(buffer,0,buffer.Length);
        if(output.TryGetBuffer(out var segment) && segment.Array!=null) Array.Clear(segment.Array,0,segment.Array.Length);
      }
    } catch { try { if(!p.HasExited) p.Kill(true); } catch {} throw; }
  }
  public static void Feed(string exe,string[] args,byte[] data,int timeoutSeconds) {
    FeedAsync(exe,args,data,timeoutSeconds).GetAwaiter().GetResult();
  }
  static async Task FeedAsync(string exe,string[] args,byte[] data,int timeoutSeconds) {
    using var p=Start(exe,args,true); using var cancel=new CancellationTokenSource(TimeSpan.FromSeconds(timeoutSeconds));
    try {
      var stdout=p.StandardOutput.BaseStream.CopyToAsync(Stream.Null,cancel.Token);
      var stderr=p.StandardError.BaseStream.CopyToAsync(Stream.Null,cancel.Token);
      await p.StandardInput.BaseStream.WriteAsync(data.AsMemory(),cancel.Token); p.StandardInput.Close();
      await p.WaitForExitAsync(cancel.Token); await Task.WhenAll(stdout,stderr);
      if(p.ExitCode!=0) throw new Exception("O restauro de verificação falhou.");
    } catch { try { if(!p.HasExited) p.Kill(true); } catch {} throw; }
  }
}
'@

$docker = (Get-Command docker -CommandType Application -ErrorAction Stop | Select-Object -First 1).Source
$archiveLimit = $MaxArchiveMiB * 1024 * 1024
$entropy = [Text.Encoding]::UTF8.GetBytes("LTFT:$Database-backup:DPAPI:1")
$definitions=@{
    catalog=@{
        Tables=@('supplier_categories','suppliers','supplier_addresses','supplier_certificates','supplier_certificate_history',
          'supplier_invoices','supplier_payments','supplier_payment_allocations','supplier_documents','supplier_edit_history',
          'additional_fees','request_operations','billing_zones','billing_zone_postal_codes','operational_service_zones')
        LargeTables=@('postal_code_reference','european_postal_reference')
        Essential=@('suppliers','supplier_invoices','supplier_payments','supplier_documents','request_operations',
          'billing_zones','billing_zone_postal_codes','operational_service_zones','postal_code_reference','european_postal_reference')
        Sequences=@('supplier_code_seq','supplier_edit_history_id_seq')
        FixtureTable='suppliers'
    }
    pricing=@{
        Tables=@('pricing_plans','pricing_routes','pricing_brackets','service_price_groups','request_operations',
          'customer_pricing_plans','customer_price_audit','plan_fee_assignments','plan_fee_audit',
          'customer_fee_overrides','customer_fee_override_audit','pricing_edit_history','additional_fees')
        Essential=@('pricing_plans','pricing_routes','pricing_brackets','service_price_groups','request_operations',
          'customer_pricing_plans','customer_price_audit','plan_fee_assignments','plan_fee_audit',
          'customer_fee_overrides','customer_fee_override_audit','pricing_edit_history','additional_fees')
        Sequences=@('customer_price_audit_id_seq','plan_fee_audit_id_seq','customer_fee_override_audit_id_seq','pricing_edit_history_id_seq')
        LargeTables=@()
        FixtureTable='pricing_plans'
    }
    shipment=@{
        Tables=@('shipments','shipment_history','collection_requests','pickup_tasks','customer_recipient_preferences','request_operations')
        OptionalTables=@('notification_outbox','email_notification_delivery')
        Essential=@('shipments','shipment_history','collection_requests','pickup_tasks','request_operations')
        LargeTables=@()
        Sequences=@('shipment_number_seq','collection_request_number_seq')
        FixtureTable='shipments'
    }
    supplier=@{
        Tables=@('supplier_categories','suppliers','supplier_addresses','supplier_certificates','supplier_certificate_history',
          'supplier_invoices','supplier_payments','supplier_payment_allocations','supplier_documents','supplier_edit_history','request_operations')
        Essential=@('supplier_categories','suppliers','supplier_certificates','supplier_certificate_history','supplier_documents','request_operations')
        LargeTables=@()
        Sequences=@('supplier_code_seq','supplier_edit_history_id_seq')
        FixtureTable='suppliers'
    }
}
$definition=$definitions[$Database]
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$work = Join-Path $projectRoot 'work'
$backupDir = Join-Path $work "protected-$Database-backups"
foreach ($directory in @($work,$backupDir)) {
    if (-not [IO.Directory]::Exists($directory)) { [void][IO.Directory]::CreateDirectory($directory) }
    if ((Get-Item -LiteralPath $directory -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) {
        throw 'O diretório de backups não pode ser um link ou junction.'
    }
}
function Invoke-Docker([string[]]$Arguments, [int]$Limit=8192, [int]$Timeout=60) {
    return ,([LtftBackupProcess]::Capture($docker,$Arguments,$Limit,$Timeout))
}
function Invoke-DockerText([string[]]$Arguments, [int]$Timeout=60) {
    return [Text.Encoding]::UTF8.GetString((Invoke-Docker $Arguments 1048576 $Timeout)).Trim()
}
function Get-BackupPath([string]$Name) {
    if ($Name -notmatch "^$Database-[0-9]{8}T[0-9]{6}Z-[a-f0-9]{32}\.dpapi$") { throw 'Nome de backup inválido.' }
    return Join-Path $backupDir $Name
}
function Write-Protected([byte[]]$Data, [string]$Path) {
    $cipher = [Security.Cryptography.ProtectedData]::Protect($Data,$entropy,[Security.Cryptography.DataProtectionScope]::CurrentUser)
    try {
        $file = [IO.File]::Open($Path,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
        try { $file.Write($cipher,0,$cipher.Length); $file.Flush($true) } finally { $file.Dispose() }
    } finally { [Array]::Clear($cipher,0,$cipher.Length) }
}
function Read-Protected([string]$Path) {
    $info=Get-Item -LiteralPath $Path -Force
    if (($info.Attributes -band [IO.FileAttributes]::ReparsePoint) -or $info.PSIsContainer -or $info.Length -gt ($archiveLimit+1048576)) {
        throw 'Backup inválido ou maior do que o limite configurado.'
    }
    $cipher=[IO.File]::ReadAllBytes($Path)
    try {
        $clear=[Security.Cryptography.ProtectedData]::Unprotect($cipher,$entropy,[Security.Cryptography.DataProtectionScope]::CurrentUser)
        if ($clear.Length -gt $archiveLimit) { [Array]::Clear($clear,0,$clear.Length); throw 'Arquivo maior do que o limite configurado.' }
        return ,$clear
    } finally { [Array]::Clear($cipher,0,$cipher.Length) }
}
function New-DisposablePostgres {
    [void](Invoke-DockerText @('image','inspect','postgres:16-alpine')) # never pull an image
    $name='ltft-backup-verify-'+[Guid]::NewGuid().ToString('N')
    try {
        [void](Invoke-DockerText @('run','-d','--rm','--pull=never','--name',$name,'--network','none','--log-driver','none','--tmpfs','/var/lib/postgresql/data:rw,size=256m','-e','POSTGRES_HOST_AUTH_METHOD=trust','postgres:16-alpine') 120)
        $inspection=(Invoke-DockerText @('inspect',$name) 60 | ConvertFrom-Json)[0]
        if ($inspection.HostConfig.NetworkMode -ne 'none' -or $inspection.HostConfig.LogConfig.Type -ne 'none' -or -not $inspection.HostConfig.Tmpfs.'/var/lib/postgresql/data' -or $inspection.Mounts.Count -ne 0) {
            throw 'O PostgreSQL descartável não está isolado como esperado.'
        }
        $ready=$false
        for($i=0;$i -lt 90;$i++) {
            try { [void](Invoke-DockerText @('exec',$name,'pg_isready','-U','postgres') 10); $ready=$true; break } catch { Start-Sleep -Seconds 2 }
        }
        if (-not $ready) { throw 'O PostgreSQL descartável não ficou pronto.' }
        return $name
    } catch {
        try { [void](Invoke-DockerText @('stop','-t','3',$name) 30) } catch {}
        throw
    }
}
function Remove-DisposablePostgres([string]$Name) {
    if ($Name -notmatch '^ltft-backup-verify-[a-f0-9]{32}$') { throw 'Alvo de paragem inválido.' }
    [void](Invoke-DockerText @('stop','-t','3',$Name) 30)
}
function Get-Dump([string]$Container,[string]$User,[string]$Database) {
    return ,(Invoke-Docker @('exec',$Container,'pg_dump','-U',$User,'-d',$Database,'-Fc','--no-owner','--no-acl') $archiveLimit 300)
}
function Restore-Disposable([string]$Container,[string]$Database,[byte[]]$Data) {
    [LtftBackupProcess]::Feed($docker,@('exec','-i',$Container,'pg_restore','-U','postgres','-d',$Database,'--exit-on-error','--no-owner','--no-privileges'),$Data,300)
}
function Assert-EssentialTables([string]$Container,[string]$TargetDb) {
    $conditions=$definition.Essential | ForEach-Object { "to_regclass('public.$_') is not null" }
    $query="select case when $($conditions -join ' and ') then 'OK' else 'MISSING' end"
    $result=Invoke-DockerText @('exec',$Container,'psql','-U','postgres','-d',$TargetDb,'-v','ON_ERROR_STOP=1','-Atc',$query) 60
    if ($result -ne 'OK') { throw 'O restauro não contém as tabelas obrigatórias.' }
}
function Assert-WorkWritersStopped {
    if (-not $ConfirmStoppedWriters) { throw 'É obrigatório parar as escritas e confirmar com -ConfirmStoppedWriters.' }
    $ids=Invoke-DockerText @('ps','-q','--filter','label=com.docker.compose.project=gls-management-platform') 60
    foreach ($id in ($ids -split '\s+' | Where-Object { $_ })) {
        if ($id -notmatch '^[a-f0-9]{12,64}$') { throw 'Contentor de trabalho não identificável.' }
        $item=(Invoke-DockerText @('inspect',$id) 60 | ConvertFrom-Json)[0]
        $service=$item.Config.Labels.'com.docker.compose.service'
        # Fail closed for unknown application, proxy, worker and infrastructure
        # processes. Other named PostgreSQL services may remain online.
        if ($service -notmatch '^[a-z0-9-]+-postgres$') { throw 'Há serviços do projeto de trabalho ativos; pare-os antes de comparar.' }
    }
}
function Assert-WorkSource {
    $source="gls-management-platform-$Database-postgres-1"
    $inspection=(Invoke-DockerText @('inspect',$source) 60 | ConvertFrom-Json)[0]
    if (-not $inspection.State.Running -or $inspection.Config.Labels.'com.docker.compose.project' -ne 'gls-management-platform' -or
        $inspection.Config.Labels.'com.docker.compose.service' -ne "$Database-postgres") { throw 'A origem esperada não está disponível.' }
    return $source
}
function Compare-Database([string]$Source,[string]$SourceUser,[string]$SourceDb,[string]$Target,[string]$TargetDb) {
    $tables=@($definition.Tables)
    foreach($table in $definition.OptionalTables) {
        $query="SELECT CASE WHEN to_regclass('public.$table') IS NULL THEN 'ABSENT' ELSE 'PRESENT' END"
        $left=Invoke-DockerText @('exec',$Source,'psql','-X','-q','-U',$SourceUser,'-d',$SourceDb,'-v','ON_ERROR_STOP=1','-Atc',$query) 60
        $right=Invoke-DockerText @('exec',$Target,'psql','-X','-q','-U','postgres','-d',$TargetDb,'-v','ON_ERROR_STOP=1','-Atc',$query) 60
        if($left -notin @('PRESENT','ABSENT') -or $left -cne $right) { throw 'Uma tabela opcional diverge entre origem e restauro.' }
        if($left -eq 'PRESENT') { $tables+= $table }
    }
    foreach ($table in $tables) {
        # Exact counts plus a deterministic SHA-256 of the sorted row hashes.
        # Only digests leave PostgreSQL; neither data nor digests are printed.
        # Refuse larger tables before an unbounded string aggregation can exhaust
        # memory on this computer; never treat a truncated comparison as valid.
        $query="BEGIN READ ONLY; SET LOCAL statement_timeout='120s'; SET LOCAL work_mem='4MB'; WITH rows AS MATERIALIZED (SELECT encode(sha256(convert_to(row_to_json(t)::text,'UTF8')),'hex') AS h FROM $table t LIMIT 100001) SELECT count(*)::text || ':' || encode(sha256(convert_to(coalesce(string_agg(h,'' ORDER BY h),''),'UTF8')),'hex') FROM rows; COMMIT;"
        $left=Invoke-DockerText @('exec',$Source,'psql','-X','-q','-U',$SourceUser,'-d',$SourceDb,'-v','ON_ERROR_STOP=1','-Atc',$query) 150
        $right=Invoke-DockerText @('exec',$Target,'psql','-X','-q','-U','postgres','-d',$TargetDb,'-v','ON_ERROR_STOP=1','-Atc',$query) 150
        if ($left -notmatch '^[0-9]+:[a-f0-9]{64}$' -or $right -notmatch '^[0-9]+:[a-f0-9]{64}$') { throw 'Não foi possível comparar uma tabela; não prosseguir com o corte.' }
        if ([long]($left -split ':')[0] -gt 100000 -or [long]($right -split ':')[0] -gt 100000) { throw 'Uma tabela excede o limite seguro de comparação; não prosseguir com o corte.' }
        if ($left -cne $right) { throw 'O restauro diverge da origem numa tabela; não prosseguir com o corte.' }
    }
    foreach ($table in $definition.LargeTables) {
        # Stream sorted rows through SHA-256 without retaining or printing data.
        # The bounded stream fails closed rather than silently truncating output.
        $query="COPY (SELECT row_to_json(t)::text FROM $table t ORDER BY 1) TO STDOUT"
        $left=[LtftBackupProcess]::Digest($docker,@('exec','-e','PGOPTIONS=-c statement_timeout=240000 -c work_mem=4MB',$Source,'psql','-X','-q','-U',$SourceUser,'-d',$SourceDb,'-v','ON_ERROR_STOP=1','-c',$query),536870912,300)
        $right=[LtftBackupProcess]::Digest($docker,@('exec','-e','PGOPTIONS=-c statement_timeout=240000 -c work_mem=4MB',$Target,'psql','-X','-q','-U','postgres','-d',$TargetDb,'-v','ON_ERROR_STOP=1','-c',$query),536870912,300)
        if ($left -cne $right) { throw 'Uma referência postal restaurada diverge da origem; não prosseguir com o corte.' }
    }
    foreach($sequence in $definition.Sequences) {
        $query="BEGIN READ ONLY; SET LOCAL statement_timeout='30s'; SELECT last_value::text || ':' || is_called::text FROM $sequence; COMMIT;"
        $left=Invoke-DockerText @('exec',$Source,'psql','-X','-q','-U',$SourceUser,'-d',$SourceDb,'-v','ON_ERROR_STOP=1','-Atc',$query) 60
        $right=Invoke-DockerText @('exec',$Target,'psql','-X','-q','-U','postgres','-d',$TargetDb,'-v','ON_ERROR_STOP=1','-Atc',$query) 60
        if ($left -notmatch '^[0-9]+:(true|false)$' -or $left -cne $right) { throw 'O estado de uma sequência diverge; não prosseguir com o corte.' }
    }
}

if ($Mode -eq 'Export') {
    if ($CompareSource) { throw '-CompareSource só pode ser usado com -Mode Verify.' }
    Assert-WorkWritersStopped
    $source=Assert-WorkSource
    $name=$Database+'-'+[DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ')+'-'+[Guid]::NewGuid().ToString('N')+'.dpapi'
    $path=Get-BackupPath $name
    $data=Get-Dump $source $Database $Database
    try { if ($data.Length -eq 0) { throw 'A exportação está vazia.' }; Write-Protected $data $path }
    finally { [Array]::Clear($data,0,$data.Length) }
    Write-Output "Cópia cifrada criada: $path"
    Write-Output "Verificar com: pwsh -File scripts/catalog-protected-backup.ps1 -Mode Verify -Database $Database -BackupFile $name"
} elseif ($Mode -eq 'Verify') {
    if (-not $BackupFile) { throw 'Indique o nome do ficheiro com -BackupFile.' }
    if ($CompareSource) { Assert-WorkWritersStopped; $source=Assert-WorkSource }
    $path=Get-BackupPath $BackupFile
    $data=Read-Protected $path
    try {
        $container=New-DisposablePostgres
        try {
            Restore-Disposable $container 'postgres' $data
            Assert-EssentialTables $container 'postgres'
            if ($CompareSource) {
                Assert-WorkWritersStopped
                Compare-Database $source $Database $Database $container 'postgres'
                Assert-WorkWritersStopped
                Write-Output 'Contagens, hashes e sequências essenciais coincidem com a origem.'
            }
            Write-Output 'Restauro temporário aprovado: arquivo legível e tabelas essenciais presentes.'
        } finally { Remove-DisposablePostgres $container }
    } finally { [Array]::Clear($data,0,$data.Length) }
} else {
    $container=New-DisposablePostgres
    $data=$null; $restored=$null; $path=$null
    try {
        $fixtureSql="create table ltft_backup_fixture(id integer primary key, value text); insert into ltft_backup_fixture values (1,'dados ficticios'); "
        foreach($table in $definition.Tables) { $fixtureSql+="create table $table(id int); " }
        foreach($table in $definition.OptionalTables) { $fixtureSql+="create table $table(id int); " }
        foreach($table in $definition.LargeTables) { $fixtureSql+="create table $table(id int); insert into $table values (42); " }
        foreach($sequence in $definition.Sequences) { $fixtureSql+="create sequence $sequence; " }
        $fixtureSql+="insert into $($definition.FixtureTable) values (42); select setval('$($definition.Sequences[0])',42,true)"
        [void](Invoke-DockerText @('exec',$container,'psql','-U','postgres','-d','postgres','-v','ON_ERROR_STOP=1','-c',$fixtureSql) 60)
        $data=Get-Dump $container 'postgres' 'postgres'
        $name=$Database+'-'+[DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ')+'-'+[Guid]::NewGuid().ToString('N')+'.dpapi'; $path=Get-BackupPath $name
        Write-Protected $data $path
        $restored=Read-Protected $path
        [void](Invoke-DockerText @('exec',$container,'createdb','-U','postgres','ltft_restore_fixture') 60)
        Restore-Disposable $container 'ltft_restore_fixture' $restored
        Assert-EssentialTables $container 'ltft_restore_fixture'
        Compare-Database $container 'postgres' 'postgres' $container 'ltft_restore_fixture'
        [void](Invoke-DockerText @('exec',$container,'psql','-U','postgres','-d','ltft_restore_fixture','-v','ON_ERROR_STOP=1','-c',"insert into $($definition.FixtureTable) values (43)") 60)
        $divergenceCaught=$false
        try { Compare-Database $container 'postgres' 'postgres' $container 'ltft_restore_fixture' } catch {
            if ($_.Exception.Message -notmatch 'diverge da origem') { throw }
            $divergenceCaught=$true
        }
        if (-not $divergenceCaught) { throw 'Uma divergência fictícia não foi detetada.' }
        $result=Invoke-DockerText @('exec',$container,'psql','-U','postgres','-d','ltft_restore_fixture','-v','ON_ERROR_STOP=1','-Atc',"select count(*) from ltft_backup_fixture where id=1 and value='dados ficticios'") 60
        if ($result -ne '1') { throw 'Os dados fictícios restaurados não coincidem.' }
        Write-Output "Autoteste $Database aprovado: cifra DPAPI e restauro de dados fictícios em PostgreSQL isolado."
    } finally {
        if ($null -ne $data) { [Array]::Clear($data,0,$data.Length) }
        if ($null -ne $restored) { [Array]::Clear($restored,0,$restored.Length) }
        if ($path -and [IO.File]::Exists($path)) { [IO.File]::Delete($path) }
        Remove-DisposablePostgres $container
    }
}
