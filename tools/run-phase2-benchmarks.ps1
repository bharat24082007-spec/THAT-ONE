param(
    [Parameter(Mandatory)] [string] $Device,
    [string] $OutputDirectory = 'artifacts/phase2-benchmark'
)

$ErrorActionPreference = 'Stop'
$runner = 'com.thatone.vision.test/androidx.test.runner.AndroidJUnitRunner'
$bench = 'com.thatone.vision.ShelfBenchmark#compareMethodsOnTheSameClips'
$synthetic = 'com.thatone.vision.RelocatorBenchmark#syntheticEvaluation'
$methods = 'ORB,ORB_CONTEXT,ORB_ANCHORED,ORB_ANCHORED_ADAPTIVE,ORB_ANCHORED_FLOW'
$shelfHeader = 'split,method,'
$null = New-Item -Force -ItemType Directory $OutputDirectory

function Run-Instrumentation([string] $Test, [string[]] $Options) {
    $result = @(adb -s $Device shell am instrument -w -e class $Test @Options $runner)
    $result | Write-Host
    if ($LASTEXITCODE -ne 0 -or -not ($result -match '^OK \(1 test\)')) {
        throw "Instrumentation failed for $Test"
    }
}

function Save-Rows([string] $Tag, [string] $Header, [string] $RowPattern, [int] $Count, [string] $File) {
    $rows = @(adb -s $Device logcat -d -v raw -s "${Tag}:I" '*:S' |
        Where-Object { $_.StartsWith($Header) -or $_ -match $RowPattern })
    $start = [Array]::FindLastIndex([string[]] $rows, [Predicate[string]] { param($row) $row.StartsWith($Header) })
    if ($start -lt 0 -or $rows.Count - $start -ne $Count + 1) {
        throw "Expected $Count data rows from the last $Tag run"
    }
    $rows[$start..($rows.Count - 1)] | Set-Content -Encoding utf8NoBOM (Join-Path $OutputDirectory $File)
}

Run-Instrumentation $synthetic @('-e', 'syntheticMethod', 'ORB_ANCHORED_ADAPTIVE')
Save-Rows 'ThatOneBench' 'version,scenario,' '^1,[A-Za-z]+,' 384 'phase2-synthetic-api37.csv'

foreach ($run in @(
    @{ Split = 'development'; Count = 970; Name = 'phase2-shelves-development-api37.csv'; Methods = $methods },
    @{ Split = 'heldout'; Count = 1455; Name = 'phase2-shelves-legacy-api37.csv'; Methods = $methods },
    @{ Split = 'phase2-heldout'; Count = 2316; Name = 'phase2-shelves-heldout-api37.csv'; Methods = 'ORB,ORB_CONTEXT,ORB_ANCHORED_ADAPTIVE' }
)) {
    Run-Instrumentation $bench @('-e', 'shelfSplit', $run.Split, '-e', 'shelfMethods', $run.Methods)
    Save-Rows 'ThatOneShelf' $shelfHeader "^$($run.Split)," $run.Count $run.Name
}
