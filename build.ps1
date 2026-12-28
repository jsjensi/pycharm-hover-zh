param(
    [string]$IdeHome = $env:PYCHARM_HOME,
    [switch]$Test,
    [switch]$Live,
    [string]$TorchPython
)
$ErrorActionPreference = 'Stop'
if (!$IdeHome) { throw 'Set PYCHARM_HOME or pass -IdeHome with the PyCharm 2026.1.x directory.' }
$ide = (Resolve-Path -LiteralPath $IdeHome).Path
$version = (Get-Content "$ide\build.txt" -Raw).Trim()
if ($version -notmatch '^PY-261\.') { throw "Expected PyCharm 2026.1.x, found $version" }
$sqlite = "$PSScriptRoot\vendor\sqlite-jdbc-3.51.3.0.jar"
if ((Get-FileHash -LiteralPath $sqlite -Algorithm SHA256).Hash -ne '3684AC5E9BD893CBE68EB0AC1708343F66BE829B1D2B5AB317E783D05ACD5AEF') { throw 'Unexpected SQLite JDBC file' }
$cp = "$sqlite;$ide\lib\*;$ide\plugins\python-ce\lib\*;$ide\plugins\python-ce\lib\modules\*"
$build = Join-Path $PSScriptRoot "build\$([guid]::NewGuid().ToString('N'))"
$classes = "$build\classes"
$stage = "$build\package\HoverZH\lib"
$dist = Join-Path $PSScriptRoot 'dist'
New-Item -ItemType Directory -Path $classes,$stage,$dist -Force | Out-Null
Copy-Item -LiteralPath $sqlite -Destination $stage
$sourceFiles = (Get-ChildItem "$PSScriptRoot\src" -Filter '*.java' -Recurse).FullName
& javac '-J-Dfile.encoding=UTF-8' -encoding UTF-8 --release 21 -proc:none -cp $cp -d $classes $sourceFiles
if ($LASTEXITCODE) { throw 'Plugin compilation failed' }
& jar --create --file "$stage\hover-zh.jar" -C $classes . -C "$PSScriptRoot\resources" . -C $PSScriptRoot LICENSE -C $PSScriptRoot THIRD_PARTY.md
if ($LASTEXITCODE) { throw 'Plugin JAR creation failed' }
if ($Test -or $Live -or $TorchPython) {
    $tests = "$build\tests"
    $testSources = (Get-ChildItem "$PSScriptRoot\tests" -Filter '*Checks.java' -File).FullName
    & javac -encoding UTF-8 --release 21 -proc:none -cp "$stage\hover-zh.jar;$cp" -d $tests $testSources
    if ($LASTEXITCODE) { throw 'Test compilation failed' }
    $params = @()
    if ($Live) { $params += 'live' }
    & "$ide\jbr\bin\java.exe" '-Dfile.encoding=UTF-8' "-Dhoverzh.testDir=$build" -ea -cp "$tests;$stage\hover-zh.jar;$cp" local.hoverzh.Checks @params
    if ($LASTEXITCODE) { throw 'Tests failed' }
    if ($TorchPython) {
        & $TorchPython -I -B "$PSScriptRoot\tests\check_torch.py" --sample "$build\torch-sample.tsv"
        if ($LASTEXITCODE) { throw 'PyTorch sample generation failed' }
        & "$ide\jbr\bin\java.exe" -ea -cp "$tests;$stage\hover-zh.jar;$cp" local.hoverzh.TorchChecks "$build\torch-sample.tsv"
        if ($LASTEXITCODE) { throw 'PyTorch sample matching failed' }
    }
}
Add-Type -AssemblyName System.IO.Compression.FileSystem
$pluginVersion = ([xml](Get-Content "$PSScriptRoot\resources\META-INF\plugin.xml" -Raw -Encoding UTF8)).'idea-plugin'.version
$archive = "HoverZH-$pluginVersion.zip"
[IO.Compression.ZipFile]::CreateFromDirectory("$build\package", "$build\$archive")
Copy-Item -LiteralPath "$build\$archive" -Destination "$dist\$archive" -Force
Write-Output "$version -> $dist\$archive"
