param(
    [Parameter(Mandatory = $true)]
    [string] $GrimRoot
)

$ErrorActionPreference = 'Stop'
$expectedCommit = 'f48f450e50e334d85f04c0f01d63c2ac9ba7462b'
$repositoryRoot = Split-Path -Parent $PSScriptRoot
$manifestPath = Join-Path $repositoryRoot 'src\test\resources\grim-check-coverage.tsv'
$implementationRoot = Join-Path $GrimRoot 'common\src\main\java\ac\grim\grimac\checks\impl'

if (-not (Test-Path -LiteralPath $implementationRoot -PathType Container)) {
    throw "Grim check implementation directory was not found: $implementationRoot"
}

$actualCommit = (& git -C $GrimRoot rev-parse HEAD).Trim()
if ($actualCommit -ne $expectedCommit) {
    throw "Expected Grim $expectedCommit but found $actualCommit"
}

$sourceKeys = Get-ChildItem -LiteralPath $implementationRoot -Recurse -Filter '*.java' |
    ForEach-Object {
        $source = Get-Content -LiteralPath $_.FullName -Raw
        [regex]::Matches($source, 'stableKey\s*=\s*"([^"]+)"') |
            ForEach-Object { $_.Groups[1].Value }
    } |
    Sort-Object -Unique

$manifestKeys = Get-Content -LiteralPath $manifestPath |
    Where-Object { $_ -and -not $_.StartsWith('#') } |
    ForEach-Object { ($_ -split "`t", 3)[0] } |
    Sort-Object -Unique

$difference = Compare-Object -ReferenceObject $sourceKeys -DifferenceObject $manifestKeys
if ($difference) {
    $difference | Format-Table -AutoSize | Out-String | Write-Error
    throw 'Grim coverage manifest does not match the audited source tree.'
}

if ($sourceKeys.Count -ne 127) {
    throw "Expected 127 annotated checks but found $($sourceKeys.Count)."
}

Write-Output "Verified all $($sourceKeys.Count) Grim checks at $expectedCommit."
