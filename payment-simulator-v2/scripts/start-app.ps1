[CmdletBinding()]
param([switch]$Initialize,[switch]$SkipBuild,[switch]$BuildOnly,[switch]$ConfigureOnly,
      [ValidateSet('https','http')][string]$Protocol='https',
      [string]$Maven='mvn',[string]$Npm='npm',[string]$OpenSsl='openssl')
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$config=Join-Path $root '.env'
function Run([string]$File,[string[]]$Arguments) {
    & $File @Arguments
    if($LASTEXITCODE -ne 0){throw 'V2 command failed; see terminal output.'}
}
function Secret([int]$Bytes=32) { [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes($Bytes)) }
if($Initialize -and -not(Test-Path -LiteralPath $config)) {
    $values=[ordered]@{
        V2_DB_PASSWORD=(Secret); V2_CARD_KEY=(Secret); V2_MANAGEMENT_SECRET=(Secret)
        V2_ADMIN_USERNAME='Admin'; V2_ADMIN_PASSWORD=(Secret 24)
        V2_TESTER_USERNAME='Tester'; V2_TESTER_PASSWORD=(Secret 24)
        V2_WEB_BIND='127.0.0.1'; V2_WEB_PORT='8443'
        V2_WS_ALLOWED_ORIGINS='https://localhost:8443,https://127.0.0.1:8443'
        V2_HTTP_BIND='0.0.0.0'; V2_HTTP_PORT='8084'
        V2_HTTP_ALLOWED_ORIGINS='http://localhost:8084,http://127.0.0.1:8084'
        V2_NAPAS_HOST=''; V2_NAPAS_PORT='19000'; V2_NAPAS_AUTO_CONNECT='false'
        V2_ISO_ACQUIRER_ID=''; V2_DEMO_CATALOG_FILE=''
    }
    $lines=$values.GetEnumerator() | ForEach-Object { $_.Key+'='+$_.Value }
    [IO.File]::WriteAllLines($config,$lines,[Text.UTF8Encoding]::new($false))
    Write-Host 'Created separate v2 configuration. Account passwords are in the ignored .env file.'
}
if(-not(Test-Path -LiteralPath $config)){throw 'Run -Initialize or provide the separate v2 .env configuration.'}
New-Item -ItemType Directory -Force (Join-Path $root '.runtime/catalog') | Out-Null
if($Protocol -eq 'https'){
$tls=Join-Path $root '.runtime/tls'
New-Item -ItemType Directory -Force $tls | Out-Null
$certificate=Join-Path $tls 'localhost.crt';$key=Join-Path $tls 'localhost.key'
if(-not(Test-Path -LiteralPath $certificate) -or -not(Test-Path -LiteralPath $key)){
    if(-not $Initialize){throw 'Provide a TLS certificate/key in .runtime/tls or run -Initialize for a local self-signed certificate.'}
    Run $OpenSsl @('req','-x509','-newkey','rsa:3072','-sha256','-nodes','-days','365','-keyout',$key,'-out',$certificate,'-subj','/CN=localhost','-addext','subjectAltName=DNS:localhost,IP:127.0.0.1')
}
}
if($ConfigureOnly){Write-Host 'V2 configuration ready; no containers were started.';return}
if(-not $SkipBuild){
    Run $Maven @('-f',(Join-Path $root 'backend/pom.xml'),('-Dv2.build.directory='+($root.Replace('\','/')+'/backend/target/cli')),'-DskipTests','package')
    if(-not(Test-Path -LiteralPath (Join-Path $root 'frontend/node_modules'))){Run $Npm @('--prefix',(Join-Path $root 'frontend'),'ci')}
    Run $Npm @('--prefix',(Join-Path $root 'frontend'),'run','build')
}
$compose=@('compose','--project-name','acq-v2','--env-file',$config,'-f',(Join-Path $root 'infra/compose.v2.yaml'))
if($Protocol -eq 'http'){$compose+=@('-f',(Join-Path $root 'infra/compose.http.yaml'))}
Run 'docker' ($compose+@('config','--quiet'))
Run 'docker' ($compose+@('build'))
if(-not $BuildOnly){
    Run 'docker' ($compose+@('up','-d','--wait','--wait-timeout','180'))
    $portKey=if($Protocol -eq 'http'){'V2_HTTP_PORT'}else{'V2_WEB_PORT'}
    $portLine=Get-Content -LiteralPath $config | Where-Object {$_ -match ('^'+$portKey+'=') } | Select-Object -Last 1
    $port=if($portLine){($portLine -split '=',2)[1]}elseif($Protocol -eq 'http'){'8084'}else{'8443'}
    Write-Host "V2 started in $Protocol mode at ${Protocol}://localhost:$port. Existing v2 data retained; no legacy services were managed."
}
