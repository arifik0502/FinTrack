# Safer auto-commit: stages ONLY already-tracked files (git add -u), so new files such as
# keystores, exports or key files are never added. Aborts if the diff looks like it contains a secret.
$pattern = 'AIza[0-9A-Za-z_\-]{20,}|BEGIN (RSA |EC )?PRIVATE KEY|storePassword|KEYSTORE_PASSWORD|x-app-token\s*[:=]\s*\S+'
while ($true) {
    git add -u
    $diff = git diff --cached
    if ($diff) {
        if ($diff -match $pattern) {
            Write-Host "Possible secret in staged changes - unstaged, nothing committed." -ForegroundColor Red
            git reset -q
        } else {
            git commit -m "Auto update $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss')"
            git push origin master
        }
    }
    Start-Sleep -Seconds 60
}
