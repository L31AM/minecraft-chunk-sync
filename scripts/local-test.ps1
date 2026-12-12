$ErrorActionPreference = 'Stop'
# Local end-to-end test: starts a survival and a creative test server, syncs a test build,
# checks it on creative, tests undo and locks, then stops both servers.
#
# Setup (once): create scripts/local-test.config.ps1 (ignored by git) with:
#   $java = 'C:\path\to\java-25\bin\java.exe'
#   $root = 'C:\path\to\servers'          # folder that holds the two test servers
#   $survivalName = 'Testing1S'               # optional, these are the defaults
#   $creativeName = 'Testing2C'
# Both servers need Fabric API + ChunkSync, role survival/creative, and the same queueDir.
$survivalName = 'Testing1S'
$creativeName = 'Testing2C'
$cfg = Join-Path $PSScriptRoot 'local-test.config.ps1'
if (-not (Test-Path $cfg)) { throw "Missing $cfg - see the comment at the top of this script." }
. $cfg

function Start-Mc($name) {
    $dir = Join-Path $root $name
    $log = Join-Path $dir 'logs\latest.log'
    if (Test-Path $log) { Remove-Item $log }   # the server rotates it anyway; start from a clean file
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $java
    $psi.Arguments = '-Xmx2G -jar fabric-server-launch.jar nogui'
    $psi.WorkingDirectory = $dir
    $psi.UseShellExecute = $false
    $psi.RedirectStandardInput = $true
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $p = [System.Diagnostics.Process]::Start($psi)
    $p.BeginOutputReadLine(); $p.BeginErrorReadLine()
    return @{ p = $p; log = $log; name = $name }
}
function Wait-Log($s, $pattern, $sec) {
    $end = (Get-Date).AddSeconds($sec)
    while ((Get-Date) -lt $end) {
        if ((Test-Path $s.log) -and (Select-String -Path $s.log -Pattern $pattern -Quiet)) { return $true }
        if ($s.p.HasExited) { throw "$($s.name) exited" }
        Start-Sleep -Milliseconds 500
    }
    throw "$($s.name): timed out waiting for '$pattern'"
}
function Send($s, $cmd) { $s.p.StandardInput.WriteLine($cmd); $s.p.StandardInput.Flush(); Start-Sleep -Milliseconds 300 }

$S = Start-Mc $survivalName
$C = Start-Mc $creativeName
try {
    Wait-Log $S 'Done \(' 180 | Out-Null; Send $S ''
    Wait-Log $C 'Done \(' 180 | Out-Null; Send $C ''
    Write-Host 'both servers up'

    # creative: things that should be replaced, removed, or left alone
    Send $C 'forceload add 0 0 95 95'
    Start-Sleep 3
    Send $C 'setblock 2 100 2 minecraft:glass'
    Send $C 'fill 0 99 0 15 99 15 minecraft:barrier'
    Send $C 'kill @e[type=!minecraft:player,x=0,y=-64,z=0,dx=32,dy=400,dz=16]'   # leftovers from an earlier run
    Send $C 'summon minecraft:pig 8 100 8 {NoAI:1b}'
    Send $C 'setblock 90 100 90 minecraft:emerald_block'

    # survival: the build we want to copy
    Send $S 'forceload add 0 0 31 15'
    Start-Sleep 3
    Send $S 'fill 0 99 0 31 99 15 minecraft:stone'
    Send $S 'setblock 2 100 2 minecraft:diamond_block'
    Send $S 'setblock 3 100 2 minecraft:chest'
    Send $S 'item replace block 3 100 2 container.0 with minecraft:diamond 5'
    Send $S 'summon minecraft:cow 5 100 5 {NoAI:1b}'
    Send $S 'summon minecraft:armor_stand 6 100 6'
    Send $S 'summon minecraft:oak_boat 10 100 10 {Passengers:[{id:"minecraft:villager",NoAI:1b}]}'   # a rider must come along
    Send $S 'setblock 20 100 4 minecraft:gold_block'
    Send $S 'forceload remove all'
    Start-Sleep 2

    $t0 = Get-Date
    Send $S 'sync admin send 0 0 1 0'
    Send $S 'sync help'
    Wait-Log $S 'Queued job' 120 | Out-Null
    Write-Host ("survival capture+write: {0:N1}s" -f ((Get-Date) - $t0).TotalSeconds)
    Wait-Log $C 'Applied job' 180 | Out-Null
    Write-Host ("until applied in creative: {0:N1}s" -f ((Get-Date) - $t0).TotalSeconds)
    Wait-Log $S 'Done! ' 30 | Out-Null
    Write-Host 'survival got the done notice'

    Send $C 'execute if block 2 100 2 minecraft:diamond_block run say CHECK_DIAMOND_OK'
    Send $C 'execute if block 20 100 4 minecraft:gold_block run say CHECK_CHUNK2_OK'
    Send $C 'execute if items block 3 100 2 container.0 minecraft:diamond run say CHECK_CHEST_OK'
    Send $C 'execute if entity @e[type=minecraft:cow,x=0,y=90,z=0,dx=16,dy=30,dz=16] run say CHECK_COW_OK'
    Send $C 'execute if entity @e[type=minecraft:armor_stand,x=0,y=90,z=0,dx=16,dy=30,dz=16] run say CHECK_STAND_OK'
    Send $C 'execute as @e[type=minecraft:villager,x=0,y=90,z=0,dx=16,dy=30,dz=16] on vehicle if entity @s[type=minecraft:oak_boat] run say CHECK_RIDER_OK'
    Send $C 'execute unless entity @e[type=minecraft:pig] run say CHECK_PIG_GONE_OK'
    Send $C 'execute if block 0 99 0 minecraft:stone run say CHECK_FLOOR_OK'
    Send $C 'execute if block 90 100 90 minecraft:emerald_block run say CHECK_UNTOUCHED_OK'
    Start-Sleep 2

    Send $C 'sync undo'
    Wait-Log $C 'Restored ' 180 | Out-Null
    Send $C 'execute if block 2 100 2 minecraft:glass run say CHECK_UNDO_GLASS_OK'
    Send $C 'execute if entity @e[type=minecraft:pig] run say CHECK_UNDO_PIG_OK'
    Send $C 'execute unless entity @e[type=minecraft:cow] run say CHECK_UNDO_COW_GONE_OK'
    Send $C 'execute if block 0 99 0 minecraft:barrier run say CHECK_UNDO_FLOOR_OK'
    Start-Sleep 2
    # nether: one chunk with a gold block
    Send $S 'execute in minecraft:the_nether run forceload add 0 0'
    Start-Sleep 3
    Send $S 'execute in minecraft:the_nether run setblock 1 64 1 minecraft:gold_block'
    Send $S 'execute in minecraft:the_nether run forceload remove all'
    Send $S 'execute in minecraft:the_nether run sync admin send 0 0 0 0'
    Wait-Log $S 'Done! 1 chunks' 180 | Out-Null
    Send $C 'execute in minecraft:the_nether run forceload add 0 0'
    Start-Sleep 3
    Send $C 'execute in minecraft:the_nether if block 1 64 1 minecraft:gold_block run say CHECK_NETHER_OK'
    Send $C 'execute in minecraft:the_nether run forceload remove all'
    Start-Sleep 2
    # locks: chunk (1,0) locked by the server on creative -> skipped, chunk (0,0) still applied
    Send $C 'sync admin lock 1 0'
    Start-Sleep 3   # survival re-reads locks.json every 2 seconds
    Send $S 'sync admin send 0 0 1 0'
    Wait-Log $C 'locked chunk\(s\) were skipped' 180 | Out-Null
    Wait-Log $S 'locked chunk\(s\) were skipped' 30 | Out-Null
    Send $C 'execute if block 2 100 2 minecraft:diamond_block run say CHECK_LOCK_OTHER_APPLIED_OK'
    Send $C 'execute unless block 20 100 4 minecraft:gold_block run say CHECK_LOCK_SKIPPED_OK'
    Send $C 'sync admin unlock 1 0'
    Send $C 'sync help'
    Start-Sleep 2
}
finally {
    foreach ($srv in @($S, $C)) { if ($srv -and -not $srv.p.HasExited) { Send $srv 'forceload remove all'; Send $srv 'stop' } }
    foreach ($srv in @($S, $C)) { if ($srv) { if (-not $srv.p.WaitForExit(60000)) { $srv.p.Kill() } } }
}
Write-Host '--- results (creative)'
Select-String -Path $C.log -Pattern 'CHECK_\w+' -AllMatches | ForEach-Object { $_.Matches.Value } | Sort-Object -Unique
Write-Host '--- chunksync / errors'
foreach ($srv in @($S, $C)) { Write-Host "[$($srv.name)]"; Select-String -Path $srv.log -Pattern 'ChunkSync|Exception|ERROR' | Select-Object -First 25 | ForEach-Object Line }
