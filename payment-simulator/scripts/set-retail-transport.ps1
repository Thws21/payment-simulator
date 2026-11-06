param(
    [ValidateSet('LocalTcp','DockerTcp')][string]$Mode='DockerTcp',
    [string]$ComposeFile='infra/compose.yaml'
)
# Compatibility entry point: all new business types use the unified TCP lab.
& (Join-Path $PSScriptRoot 'set-iso-business-bindings.ps1') -ComposeFile $ComposeFile -LocalConnection:($Mode -eq 'LocalTcp')
