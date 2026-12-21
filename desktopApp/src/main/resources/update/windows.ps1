$ErrorActionPreference = 'Stop'
$launcher = $env:POM_LAUNCHER
$package = $env:POM_PACKAGE
$root = Split-Path -Parent $launcher
$parent = Get-Process -Id $env:POM_PID
# Obtain a handle while the app is still waiting for our ready signal.
$null = $parent.Handle
$portable = $package.EndsWith('-portable.zip')
$stage = $null
$backup = $null
$stopped = $false
$moved = @()
$installed = @()
try {
    if ($portable) {
        $stage = Join-Path $root ('.pomegranate-' + [guid]::NewGuid())
        $backup = Join-Path $stage 'backup'
        New-Item -ItemType Directory -Path $backup | Out-Null
        if ((Get-FileHash -LiteralPath $package -Algorithm SHA256).Hash -ne $env:POM_SHA256) {
            throw 'Invalid portable package'
        }
        Expand-Archive -LiteralPath $package -DestinationPath $stage
        $image = Join-Path $stage 'com.chow.pomegranate'
        $entries = @('app', 'runtime', 'com.chow.pomegranate.exe')
        foreach ($entry in $entries) {
            if (!(Test-Path -LiteralPath (Join-Path $image $entry))) { throw 'Incomplete portable image' }
        }
    }
    Set-Content -LiteralPath $env:POM_READY -Value 'ready'
    if (!$parent.WaitForExit(60000)) { throw 'Application is still running' }
    $stopped = $true
    if ((Get-FileHash -LiteralPath $package -Algorithm SHA256).Hash -ne $env:POM_SHA256) {
        throw 'Invalid package'
    }
    if ($portable) {
        # Preserve unrelated files next to the portable launcher.
        try {
            foreach ($entry in $entries) {
                Move-Item -LiteralPath (Join-Path $root $entry) -Destination $backup
                $moved += $entry
                Move-Item -LiteralPath (Join-Path $image $entry) -Destination $root
                $installed += $entry
            }
            Start-Process -FilePath $launcher -WorkingDirectory $root
            $stopped = $false
            $backup = $null
        } catch {
            foreach ($entry in $installed) {
                Move-Item -LiteralPath (Join-Path $root $entry) -Destination $image
            }
            foreach ($entry in $moved) {
                Move-Item -LiteralPath (Join-Path $backup $entry) -Destination $root
            }
            $backup = $null
            throw
        }
    } else {
        $msi = Join-Path $env:SystemRoot 'System32\msiexec.exe'
        $arguments = '/i ' + [char]34 + $package + [char]34 + ' /passive /norestart'
        $result = Start-Process -FilePath $msi -ArgumentList $arguments -Wait -PassThru
        if ($result.ExitCode -notin 0,3010) { throw ('Installer exit code ' + $result.ExitCode) }
    }
} finally {
    if ($stopped) { Start-Process -FilePath $launcher -WorkingDirectory $root }
    if ($stage -and (!$backup -or !$moved.Count)) {
        Remove-Item -LiteralPath $stage -Recurse -Force
    }
}
