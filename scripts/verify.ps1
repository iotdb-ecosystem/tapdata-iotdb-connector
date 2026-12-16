param(
    [switch]$It
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$mavenArgs = @(
    "-B",
    "-f", (Join-Path $root "connectors\pom.xml"),
    "-pl", "iotdb-connector",
    "-am"
)

if ($It) {
    if (-not $env:IOTDB_IT_HOST) {
        Write-Error "Set IOTDB_IT_HOST (and IOTDB_IT_PORT if not 6667) before running -It."
        exit 2
    }
    $mavenArgs += @("-Dtest=IoTDBConnectorIT,IoTDBPrecisionIT", "test")
} else {
    $mavenArgs += "test"
}

& mvn @mavenArgs
exit $LASTEXITCODE
