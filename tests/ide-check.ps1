param(
    [string]$IdeHome = $env:PYCHARM_HOME,
    [switch]$Live
)
$ErrorActionPreference = 'Stop'
if (!$IdeHome) { throw 'Set PYCHARM_HOME or pass -IdeHome with the PyCharm 2026.1.x directory.' }
$ide = (Resolve-Path -LiteralPath $IdeHome).Path
$root = (Resolve-Path -LiteralPath "$PSScriptRoot\..").Path
$sandbox = Join-Path $root "build\ide-$([guid]::NewGuid().ToString('N'))"
$cp = "$ide\lib\*;$ide\plugins\python-ce\lib\*;$ide\plugins\python-ce\lib\modules\*"
New-Item -ItemType Directory -Path "$sandbox\config","$sandbox\plugins\probe\lib","$sandbox\probe\META-INF" -Force | Out-Null
Add-Type -AssemblyName System.IO.Compression.FileSystem
$pluginVersion = ([xml](Get-Content "$root\resources\META-INF\plugin.xml" -Raw -Encoding UTF8)).'idea-plugin'.version
[IO.Compression.ZipFile]::ExtractToDirectory("$root\dist\HoverZH-$pluginVersion.zip", "$sandbox\plugins")
& javac -encoding UTF-8 --release 21 -proc:none -cp "$cp;$sandbox\plugins\HoverZH\lib\*" -d "$sandbox\probe" "$PSScriptRoot\IdeCheck.java"
if ($LASTEXITCODE) { throw 'IDE probe compilation failed' }
@'
<idea-plugin>
  <id>local.hoverzh.test</id>
  <name>HoverZH sandbox test</name>
  <vendor>HoverZH</vendor>
  <version>1</version>
  <depends>local.hoverzh.python</depends>
  <depends>com.intellij.modules.python</depends>
  <extensions defaultExtensionNs="com.intellij">
    <appStarter id="hoverZhTest" implementation="local.hoverzh.test.IdeCheck"/>
  </extensions>
</idea-plugin>
'@ | Set-Content -LiteralPath "$sandbox\probe\META-INF\plugin.xml" -Encoding ASCII
& jar --create --file "$sandbox\plugins\probe\lib\probe.jar" -C "$sandbox\probe" .
if ($LASTEXITCODE) { throw 'Probe JAR creation failed' }
$launch = (Get-Content "$ide\product-info.json" -Raw | ConvertFrom-Json).launch[0]
$boot = ($launch.bootClassPathJarNames | ForEach-Object { "$ide\lib\$_" }) -join ';'
$jvm = @($launch.additionalJvmArguments | Where-Object { $_ -notmatch 'idea.paths.selector|splash' } | ForEach-Object { $_.Replace('%IDE_HOME%', $ide) })
$jvm += @('-Xmx768m', '-XX:ActiveProcessorCount=2','-Dfile.encoding=UTF-8','-Djava.awt.headless=true',
          '-Djava.nio.file.spi.DefaultFileSystemProvider=com.intellij.platform.core.nio.fs.MultiRoutingFileSystemProvider',
          '-Didea.is.internal=false', '-Didea.check.for.updates=false', '-Dide.no.platform.update=true',
          "-Didea.home.path=$ide", "-Didea.config.path=$sandbox\config", "-Didea.system.path=$sandbox\system",
          "-Didea.plugins.path=$sandbox\plugins", "-Didea.log.path=$sandbox\log", "-Dhoverzh.live=$($Live.IsPresent)")
Write-Output "Isolated test: $sandbox"
$runs = if ($Live) { @('live') } else { @('write','read') }
foreach ($run in $runs) {
    & "$ide\jbr\bin\java.exe" @jvm "-Dhoverzh.phase=$run" -cp $boot $launch.mainClass hoverZhTest
    if ($LASTEXITCODE) { throw "IDE smoke test ($run) failed. See $sandbox\log\idea.log" }
}
