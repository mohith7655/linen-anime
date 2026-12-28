# Runs the sync test against local Firebase emulators with the real security rules. The live project is never touched:
# Firebase keeps projects whose name begins with "demo-" on this computer.
# Needs Node.js, firebase-tools and Java 21 (JAVA_HOME).
param([string]$Out = "$PSScriptRoot\zig-out")
$work = Join-Path $env:TEMP 'linen-synctest'
New-Item -ItemType Directory -Force $work | Out-Null
Copy-Item "$PSScriptRoot\..\firestore.rules" $work
'{"firestore":{"rules":"firestore.rules"},"emulators":{"auth":{"port":9399},"firestore":{"port":8399},"ui":{"enabled":false},"singleProjectMode":true}}' |
    Out-File -Encoding ascii "$work\firebase.json"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
Push-Location $work
try { firebase emulators:exec --project demo-linen --only auth,firestore "`"$Out\bin\synctest.exe`"" } finally { Pop-Location }
exit $LASTEXITCODE
