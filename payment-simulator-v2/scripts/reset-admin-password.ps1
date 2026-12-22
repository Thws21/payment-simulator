[CmdletBinding()]
param(
    [string]$EnvFile=(Join-Path (Split-Path $PSScriptRoot -Parent) '.env'),
    [string]$BaseUri='http://127.0.0.1:18082'
)
$ErrorActionPreference='Stop'
$client=$null; $handler=$null; $request=$null; $response=$null; $values=@{}; $failed=$false
try {
    Add-Type -AssemblyName System.Net.Http
    $uri=[Uri]$BaseUri
    if(-not $uri.IsAbsoluteUri -or $uri.Scheme -ne 'http' -or -not $uri.IsLoopback -or
        $uri.UserInfo -or $uri.Query -or $uri.Fragment -or $uri.AbsolutePath -ne '/') { throw 'Invalid management URL' }
    foreach($line in [IO.File]::ReadAllLines((Resolve-Path -LiteralPath $EnvFile).Path)) {
        if($line -match '^\s*(V2_ADMIN_PASSWORD|V2_MANAGEMENT_SECRET)=(.*)$') {
            $name=$Matches[1]; $value=$Matches[2]
            if($values.ContainsKey($name)) { throw 'Duplicate configuration key' }
            if($value.Length -ge 2 -and (($value.StartsWith('"') -and $value.EndsWith('"')) -or ($value.StartsWith("'") -and $value.EndsWith("'")))) { $value=$value.Substring(1,$value.Length-2) }
            $values[$name]=$value
        }
    }
    if($values['V2_ADMIN_PASSWORD'] -cnotmatch '^[!-~]{8,128}$' -or $values['V2_MANAGEMENT_SECRET'] -cnotmatch '^[!-~]{32,256}$') { throw 'Invalid configuration' }
    $handler=[System.Net.Http.HttpClientHandler]::new(); $handler.AllowAutoRedirect=$false; $handler.UseCookies=$false; $handler.UseProxy=$false
    $client=[System.Net.Http.HttpClient]::new($handler); $client.Timeout=[TimeSpan]::FromSeconds(15)
    $request=[System.Net.Http.HttpRequestMessage]::new([System.Net.Http.HttpMethod]::Post,($uri.GetLeftPart([UriPartial]::Authority)+'/internal/v1/admin-password/recover'))
    [void]$request.Headers.TryAddWithoutValidation('X-ACQ-Management-Key',$values['V2_MANAGEMENT_SECRET'])
    $body=@{password=$values['V2_ADMIN_PASSWORD']} | ConvertTo-Json -Compress
    $request.Content=[System.Net.Http.StringContent]::new($body,[Text.Encoding]::UTF8,'application/json')
    # Listener accepts exact application/json; body is ASCII by policy.
    $request.Content.Headers.ContentType.CharSet=$null
    $response=$client.SendAsync($request).GetAwaiter().GetResult()
    if(-not $response.IsSuccessStatusCode) { throw 'Recovery rejected' }
    $result=$response.Content.ReadAsStringAsync().GetAwaiter().GetResult() | ConvertFrom-Json
    if($result.code -ne 'ADMIN_PASSWORD_RECOVERED') { throw 'Unexpected response' }
    Write-Output 'ADMIN password recovered from .env. All ADMIN sessions ended. Sign in again.'
} catch {
    [Console]::Error.WriteLine('ADMIN recovery failed. Check v2 status, loopback management URL, .env and management key. No password was printed.')
    $failed=$true
} finally {
    if($response){$response.Dispose()}; if($request){$request.Dispose()}
    if($client){$client.Dispose()}elseif($handler){$handler.Dispose()}
    $values.Clear(); $value=$null; $body=$null; $result=$null
}
if($failed){exit 1}
