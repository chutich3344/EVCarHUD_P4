# LANE P4 Auto Runner V2 (repo EVCarHUD_P4). Mặc định HOLD. Không đụng Runner EVCarHUD_Android hay 3D Map.
param(
    [ValidateSet('Check','Install','Activate','Tick','Drain','Resume','Rollback','Status','Isolation')]
    [string]$Action = 'Status',
    [switch]$PrivateDriveConfirmed
)
$ErrorActionPreference = 'Stop'
$name = 'LANE P4 Auto Runner V2'
$legacy = @('LANE Auto Runner V1', 'LANE Auto Runner V2')   # Runner cũ ở EVCarHUD_Android
$core = Join-Path $PSScriptRoot 'tools\autorunner\v2\main.py'
$homeV2 = Join-Path $PSScriptRoot '.autorunner\v2'
$drain = Join-Path $homeV2 'drain'
$env:PYTHONUTF8 = '1'
$env:JAVA_HOME = "$env:USERPROFILE\.jdks\jbr-17.0.14"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:Path = "$env:USERPROFILE\.local\bin;$env:APPDATA\npm;$env:ProgramFiles\Git\cmd;$env:ProgramFiles\Git\bin;$env:ANDROID_HOME\platform-tools;$env:Path"
$python = (Get-Command python.exe).Source

function Invoke-V2Core([string]$Mode) {
    & $python -B $core $Mode
    if ($LASTEXITCODE -ne 0) { throw "V2 $Mode failed ($LASTEXITCODE)" }
}

# Cách ly: không chạy khi có Runner V2 của thư mục khác (EVCarHUD_Android, 3D Map...) còn sống
# hoặc task LANE cũ chưa tắt. Chỉ đọc, không dừng tiến trình của dự án khác.
function Assert-Isolated {
    $mine = (Join-Path (Resolve-Path $PSScriptRoot).Path 'tools\autorunner\').ToLower()
    $others = @(Get-CimInstance Win32_Process -Filter "Name='python.exe'" | Where-Object {
        $c = "$($_.CommandLine)".ToLower()
        $c -match 'autorunner[\\/]v2[\\/]main\.py' -and -not $c.Contains($mine)
    })
    if ($others.Count) { throw "Runner khác đang chạy (PID $($others.ProcessId -join ',')). Giữ HOLD." }
    foreach ($t in $legacy) {
        $old = Get-ScheduledTask -TaskName $t -ErrorAction SilentlyContinue
        if ($old -and $old.State -ne 'Disabled') { throw "Task $t chưa tắt. Giữ HOLD." }
    }
}

if ($Action -eq 'Status') { Invoke-V2Core once; return }
if ($Action -eq 'Check') { Invoke-V2Core check; return }
if ($Action -eq 'Isolation') { Assert-Isolated; Write-Output 'Cách ly: không thấy Runner V2 khác đang chạy.'; return }
$env:EVCARHUD_V2_LAUNCH = 'scheduler'
$task = Get-ScheduledTask -TaskName $name -ErrorAction SilentlyContinue
switch ($Action) {
    'Install' {
        # Chỉ đăng ký task ở trạng thái Disabled. Không migrate, không chạy.
        if ($task) { Write-Output "Task $name đã tồn tại ($($task.State))"; return }
        $user = "$env:USERDOMAIN\$env:USERNAME"
        $principal = New-ScheduledTaskPrincipal -UserId $user -LogonType Interactive -RunLevel Limited
        $onLogon = New-ScheduledTaskTrigger -AtLogOn -User $user
        $onLogon.Delay = 'PT2M'
        $retry = New-ScheduledTaskTrigger -Once -At (Get-Date).AddMinutes(2) -RepetitionInterval (New-TimeSpan -Minutes 2)
        $settings = New-ScheduledTaskSettingsSet -MultipleInstances IgnoreNew -StartWhenAvailable -AllowStartIfOnBatteries `
            -DontStopIfGoingOnBatteries -ExecutionTimeLimit ([TimeSpan]::Zero) -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 1) -Disable
        $ps = (Get-Command powershell.exe).Source
        $arg = "-NoProfile -NonInteractive -WindowStyle Hidden -ExecutionPolicy Bypass -File `"$PSCommandPath`" -Action Tick"
        $exec = New-ScheduledTaskAction -Execute $ps -Argument $arg -WorkingDirectory $PSScriptRoot
        Register-ScheduledTask -TaskName $name -Action $exec -Principal $principal -Trigger @($onLogon,$retry) -Settings $settings | Out-Null
        Write-Output "Đã đăng ký $name ở trạng thái Disabled."
    }
    'Activate' {
        # Chỉ chủ dự án chạy, sau khi R0 nghiệm thu. Gate vẫn HOLD đến khi có lệnh /develop trên Issue.
        if (!$task -or $task.State -ne 'Disabled' -or !$PrivateDriveConfirmed) { throw 'Cần task Disabled và -PrivateDriveConfirmed' }
        Assert-Isolated
        Invoke-V2Core check
        Invoke-V2Core migrate
        Enable-ScheduledTask -TaskName $name | Out-Null
        Start-ScheduledTask -TaskName $name
    }
    'Tick' {
        if (!$task -or $task.State -eq 'Disabled') { throw 'V2 disabled' }
        Assert-Isolated
        Invoke-V2Core serve
    }
    'Drain' {
        if (!$task) { throw 'V2 missing' }
        New-Item -Path $drain -ItemType File -Force | Out-Null
    }
    'Resume' {
        if (!$task -or $task.State -eq 'Running') { throw 'Check task state' }
        Assert-Isolated
        if (Test-Path -LiteralPath $drain) { Remove-Item -LiteralPath $drain }
        Enable-ScheduledTask -TaskName $name | Out-Null
        Start-ScheduledTask -TaskName $name
    }
    'Rollback' {
        if (!$task -or $task.State -eq 'Running' -or !(Test-Path -LiteralPath $drain)) { throw 'Drain V2 and wait first' }
        Disable-ScheduledTask -TaskName $name | Out-Null
        Invoke-V2Core export
        Unregister-ScheduledTask -TaskName $name -Confirm:$false
        Write-Output 'V2 exported. Task đã gỡ.'
    }
}
