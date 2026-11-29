# Instala firebase-tools (si hace falta) y prueba las reglas en el emulador.
# El emulador necesita Java; se usa el JDK que trae Android Studio.
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
Set-Location $PSScriptRoot
if (-not (Test-Path 'node_modules\firebase-tools')) {
    npm install --no-fund --no-audit
}
npm test *> 'resultado-reglas.txt'
$codigo = $LASTEXITCODE
Get-Content 'resultado-reglas.txt' | Select-String -Pattern '^(OK|FALLA)|pruebas|Error' | ForEach-Object { $_.Line }
Write-Host "REGLAS_EXIT=$codigo"
