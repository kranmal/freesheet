# Copies the project to a short path (Android builds fail on long Windows paths), then runs Gradle there.
# Usage: .\build.ps1 testDebugUnitTest assembleRelease      -Live also reads the real feeds in the tests
param([Parameter(ValueFromRemainingArguments)][string[]]$Tasks = @('testDebugUnitTest', 'assembleRelease'), [switch]$Live)
$tools = "$env:USERPROFILE\android-tools"
$work = "$env:USERPROFILE\.cache\freesheet-build"
New-Item -ItemType Directory -Force $work | Out-Null
robocopy $PSScriptRoot $work /MIR /XD build .gradle .kotlin out .git /NFL /NDL /NJH /NJS | Out-Null
$env:JAVA_HOME = Split-Path (Split-Path (Get-ChildItem "$tools\jdk" -Recurse -Filter javac.exe | Select-Object -First 1).FullName)
$env:ANDROID_HOME = "$tools\sdk"
$env:FREESHEET_LIVE = if ($Live) { '1' } else { '' }
$gradle = (Get-ChildItem "$tools\gradle" -Recurse -Filter gradle.bat | Select-Object -First 1).FullName
& $gradle -p $work --console=plain @Tasks
$code = $LASTEXITCODE
New-Item -ItemType Directory -Force "$PSScriptRoot\out" | Out-Null
Get-ChildItem "$work\app\build\outputs\apk" -Recurse -Filter *.apk -ErrorAction SilentlyContinue | Copy-Item -Destination "$PSScriptRoot\out"
exit $code