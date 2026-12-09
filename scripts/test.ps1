$ErrorActionPreference = 'Stop'
& "$PSScriptRoot/build.ps1"
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    $sources = @(Get-ChildItem -LiteralPath tests -Recurse -Filter '*.java' | ForEach-Object FullName)
    & javac --release 17 -encoding UTF-8 -cp out -d out $sources
    if ($LASTEXITCODE -ne 0) { throw 'Test compilation failed.' }
    & java -ea -cp out tests.ProtocolTest
    if ($LASTEXITCODE -ne 0) { throw 'Protocol tests failed.' }
    & java -ea -cp out tests.GameLogicTest
    if ($LASTEXITCODE -ne 0) { throw 'Game logic tests failed.' }
    & java -ea '-Djava.awt.headless=true' -cp out client.game.ItemKeyBindingTest
    if ($LASTEXITCODE -ne 0) { throw 'Item key binding tests failed.' }
    & java -ea -cp out tests.LobbySelectionTest
    if ($LASTEXITCODE -ne 0) { throw 'Lobby selection tests failed.' }
    & java -ea -cp out server.lobby.ItemVisibilitySocketTest
    if ($LASTEXITCODE -ne 0) { throw 'Item visibility socket tests failed.' }
    & java -ea -cp out tests.ChatIsolationTest
    if ($LASTEXITCODE -ne 0) { throw 'Chat isolation tests failed.' }
} finally {
    Pop-Location
}
