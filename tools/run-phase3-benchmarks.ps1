param(
    [Parameter(Mandatory)] [string] $Device,
    [string] $OutputDirectory = 'artifacts/phase3-benchmark'
)

$ErrorActionPreference = 'Stop'
$runner = 'com.thatone.vision.test/androidx.test.runner.AndroidJUnitRunner'
$null = New-Item -Force -ItemType Directory $OutputDirectory

function Measure-Run($test, $options, $tag, $header, $pattern, $count, $file) {
    $result = @(adb -s $Device shell am instrument -w -e class $test @options $runner)
    $result | Write-Host
    if ($LASTEXITCODE -ne 0 -or -not ($result -match '^OK \(1 test\)')) {
        throw "Instrumentation failed for $test"
    }
    $rows = @(adb -s $Device logcat -d -v raw -s "${tag}:I" '*:S' |
        Where-Object { $_.StartsWith($header) -or $_ -match $pattern })
    $start = [Array]::FindLastIndex([string[]] $rows, [Predicate[string]] { param($row) $row.StartsWith($header) })
    if ($start -lt 0 -or $rows.Count - $start -ne $count + 1) {
        throw "Expected $count data rows from the last $tag run"
    }
    $rows[$start..($rows.Count - 1)] | Set-Content -Encoding utf8NoBOM (Join-Path $OutputDirectory $file)
}

Measure-Run 'com.thatone.vision.RelocatorBenchmark#syntheticEvaluation' @('-e', 'syntheticMethod', 'ORB_DISTRIBUTED') `
    'ThatOneBench' 'version,scenario,' '^1,[A-Za-z]+,' 384 'phase3-synthetic-api37.csv'
$bench = 'com.thatone.vision.ShelfBenchmark#compareMethodsOnTheSameClips'
$methods = 'ORB_ANCHORED_ADAPTIVE,ORB_DISTRIBUTED'
Measure-Run $bench @('-e', 'shelfSplit', 'heldout', '-e', 'shelfMethods', $methods) `
    'ThatOneShelf' 'split,method,' '^heldout,' 582 'phase3-shelves-legacy-api37.csv'
Measure-Run $bench @('-e', 'shelfSplit', 'phase2-heldout', '-e', 'shelfMethods', $methods) `
    'ThatOneShelf' 'split,method,' '^phase2-heldout,' 1544 'phase3-shelves-heldout-api37.csv'
