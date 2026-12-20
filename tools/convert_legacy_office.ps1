param(
    [Parameter(Mandatory = $true)]
    [string]$SourceRoot,

    [Parameter(Mandatory = $true)]
    [string]$OutputRoot
)

$ErrorActionPreference = "Stop"

function Resolve-FullPath {
    param([string]$Path)

    if (-not (Test-Path -LiteralPath $Path)) {
        throw "Path does not exist: $Path"
    }

    return (Resolve-Path -LiteralPath $Path).Path
}

function Release-ComObject {
    param([object]$Object)

    if ($null -ne $Object) {
        [System.Runtime.InteropServices.Marshal]::FinalReleaseComObject($Object) | Out-Null
    }
}

function Get-RelativePathCompat {
    param(
        [string]$BasePath,
        [string]$FullPath
    )

    $normalizedBase = $BasePath.TrimEnd(
        [System.IO.Path]::DirectorySeparatorChar,
        [System.IO.Path]::AltDirectorySeparatorChar
    )

    if (-not $FullPath.StartsWith($normalizedBase, [System.StringComparison]::OrdinalIgnoreCase)) {
        throw "Path is outside the expected base directory: $FullPath"
    }

    return $FullPath.Substring($normalizedBase.Length).TrimStart(
        [System.IO.Path]::DirectorySeparatorChar,
        [System.IO.Path]::AltDirectorySeparatorChar
    )
}

$sourceRootPath = Resolve-FullPath -Path $SourceRoot
$outputRootPath = [System.IO.Path]::GetFullPath($OutputRoot)
$outputRootPath = $outputRootPath.TrimEnd(
    [System.IO.Path]::DirectorySeparatorChar,
    [System.IO.Path]::AltDirectorySeparatorChar
)

if (-not $outputRootPath.StartsWith($sourceRootPath, [System.StringComparison]::OrdinalIgnoreCase) -and
    -not $outputRootPath.StartsWith((Get-Location).Path, [System.StringComparison]::OrdinalIgnoreCase)) {
    throw "OutputRoot must be inside the source tree or the current workspace."
}

New-Item -ItemType Directory -Path $outputRootPath -Force | Out-Null

$docFiles = @(Get-ChildItem -LiteralPath $sourceRootPath -Recurse -File -Filter "*.doc")
$xlsFiles = @(Get-ChildItem -LiteralPath $sourceRootPath -Recurse -File -Filter "*.xls")
$results = [System.Collections.Generic.List[object]]::new()
$word = $null
$excel = $null

try {
    if ($docFiles.Count -gt 0) {
        $word = New-Object -ComObject Word.Application
        $word.Visible = $false
        $word.DisplayAlerts = 0
        $word.AutomationSecurity = 3

        foreach ($file in $docFiles) {
            $relativePath = Get-RelativePathCompat -BasePath $sourceRootPath -FullPath $file.FullName
            $outputPath = Join-Path $outputRootPath ([System.IO.Path]::ChangeExtension($relativePath, ".docx"))
            New-Item -ItemType Directory -Path (Split-Path -Parent $outputPath) -Force | Out-Null

            $document = $null
            try {
                $document = $word.Documents.Open(
                    $file.FullName,
                    $false,
                    $true,
                    $false
                )
                $document.SaveAs2($outputPath, 12)
                $results.Add([pscustomobject]@{
                    source = $relativePath
                    output = $outputPath
                    type = "word"
                    status = "ok"
                    message = ""
                })
            }
            catch {
                $results.Add([pscustomobject]@{
                    source = $relativePath
                    output = $outputPath
                    type = "word"
                    status = "failed"
                    message = $_.Exception.Message
                })
            }
            finally {
                if ($null -ne $document) {
                    $document.Close($false)
                    Release-ComObject -Object $document
                }
            }
        }
    }

    if ($xlsFiles.Count -gt 0) {
        $excel = New-Object -ComObject Excel.Application
        $excel.Visible = $false
        $excel.DisplayAlerts = $false
        $excel.AskToUpdateLinks = $false
        $excel.EnableEvents = $false
        $excel.AutomationSecurity = 3

        foreach ($file in $xlsFiles) {
            $relativePath = Get-RelativePathCompat -BasePath $sourceRootPath -FullPath $file.FullName
            $outputPath = Join-Path $outputRootPath ([System.IO.Path]::ChangeExtension($relativePath, ".xlsx"))
            New-Item -ItemType Directory -Path (Split-Path -Parent $outputPath) -Force | Out-Null

            $workbook = $null
            try {
                $workbook = $excel.Workbooks.Open(
                    $file.FullName,
                    0,
                    $true
                )
                $workbook.SaveAs($outputPath, 51)
                $results.Add([pscustomobject]@{
                    source = $relativePath
                    output = $outputPath
                    type = "excel"
                    status = "ok"
                    message = ""
                })
            }
            catch {
                $results.Add([pscustomobject]@{
                    source = $relativePath
                    output = $outputPath
                    type = "excel"
                    status = "failed"
                    message = $_.Exception.Message
                })
            }
            finally {
                if ($null -ne $workbook) {
                    $workbook.Close($false)
                    Release-ComObject -Object $workbook
                }
            }
        }
    }
}
finally {
    if ($null -ne $word) {
        $word.Quit()
        Release-ComObject -Object $word
    }
    if ($null -ne $excel) {
        $excel.Quit()
        Release-ComObject -Object $excel
    }
    [GC]::Collect()
    [GC]::WaitForPendingFinalizers()
}

$logPath = Join-Path $outputRootPath "_office_conversion.json"
$results | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath $logPath -Encoding UTF8
$failed = @($results | Where-Object { $_.status -ne "ok" })

Write-Output "Converted Word files: $($docFiles.Count)"
Write-Output "Converted Excel files: $($xlsFiles.Count)"
Write-Output "Failures: $($failed.Count)"
Write-Output "Log: $logPath"

if ($failed.Count -gt 0) {
    $failed | Format-Table -AutoSize
    exit 1
}
