[CmdletBinding()]
param(
    [Parameter(Position=0)][ValidateSet('status','connect','disconnect')][string]$Action='status',
    [string]$BaseUri='http://127.0.0.1:18082',
    [string]$EnvFile
)

$ErrorActionPreference='Stop'
$client=$null
$handler=$null
$request=$null
$response=$null
$failed=$false
$key=$null
try {
    Add-Type -AssemblyName System.Net.Http
    if(-not $PSBoundParameters.ContainsKey('EnvFile')) {
        $EnvFile=Join-Path (Split-Path $PSScriptRoot -Parent) '.env'
    }
    $uri=[Uri]$BaseUri
    if(-not $uri.IsAbsoluteUri -or $uri.Scheme -ne 'http' -or -not $uri.IsLoopback -or
        $uri.UserInfo -or $uri.Query -or $uri.Fragment -or $uri.AbsolutePath -ne '/') {
        throw 'Invalid management URL'
    }
    $found=$false
    foreach($line in [IO.File]::ReadAllLines((Resolve-Path -LiteralPath $EnvFile).Path)) {
        if($line -match '^\s*V2_MANAGEMENT_SECRET\s*=(.*)$') {
            if($found) { throw 'Duplicate management key' }
            $found=$true
            $key=$Matches[1].Trim()
            if($key.Length -ge 2 -and (($key.StartsWith('"') -and $key.EndsWith('"')) -or ($key.StartsWith("'") -and $key.EndsWith("'")))) {
                $key=$key.Substring(1,$key.Length-2)
            }
        }
    }
    if(-not $found -or -not $key -or $key -cnotmatch '^[!-~]{32,256}$') { throw 'Missing or invalid management key' }
    $suffix=if($Action -eq 'status') { '' } else { '/'+$Action }
    $endpoint=$uri.GetLeftPart([UriPartial]::Authority)+'/internal/v1/napas-connection'+$suffix
    $handler=[System.Net.Http.HttpClientHandler]::new()
    $handler.AllowAutoRedirect=$false
    $handler.UseCookies=$false
    $handler.UseProxy=$false
    $client=[System.Net.Http.HttpClient]::new($handler)
    $client.Timeout=[TimeSpan]::FromSeconds(10)
    $method=if($Action -eq 'status') { [System.Net.Http.HttpMethod]::Get } else { [System.Net.Http.HttpMethod]::Post }
    $request=[System.Net.Http.HttpRequestMessage]::new($method,$endpoint)
    [void]$request.Headers.TryAddWithoutValidation('X-ACQ-Management-Key',$key)
    $response=$client.SendAsync($request).GetAwaiter().GetResult()
    if(-not $response.IsSuccessStatusCode) {
        [Console]::Error.WriteLine('ACQ management command failed (HTTP '+[int]$response.StatusCode+').')
        $failed=$true
    } else {
        $body=$response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
        $body | ConvertFrom-Json | ConvertTo-Json -Depth 12
    }
} catch {
    # Không in Exception/response body: có thể phản chiếu header hoặc secret từ peer lỗi.
    [Console]::Error.WriteLine('ACQ management command failed; check loopback URL, v2 .env management key and ACQ status.')
    $failed=$true
} finally {
    if($null -ne $response) { $response.Dispose() }
    if($null -ne $request) { $request.Dispose() }
    if($null -ne $client) { $client.Dispose() } elseif($null -ne $handler) { $handler.Dispose() }
    $key=$null
    $line=$null
}
if($failed) { exit 1 }
