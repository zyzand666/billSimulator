[CmdletBinding()]
param(
    [string]$MigrationDirectory,
    [string]$OutputPath
)

$ErrorActionPreference = "Stop"

$scriptDirectory = Split-Path -Parent $MyInvocation.MyCommand.Path
if ([string]::IsNullOrWhiteSpace($MigrationDirectory)) {
    $MigrationDirectory = Join-Path $scriptDirectory "..\src\main\resources\db\migration"
}
if ([string]::IsNullOrWhiteSpace($OutputPath)) {
    $OutputPath = Join-Path $scriptDirectory "..\postgresql_16_bill_simulator.sql"
}

$migrationDirectoryPath = (Resolve-Path -LiteralPath $MigrationDirectory).Path
$outputFilePath = [System.IO.Path]::GetFullPath($OutputPath)
$migrationFiles = @(
    Get-ChildItem -LiteralPath $migrationDirectoryPath -Filter "V*__*.sql" -File |
        Sort-Object {
            if ($_.Name -notmatch '^V(\d+)__') {
                throw "Cannot parse migration version: $($_.Name)"
            }
            [int]$Matches[1]
        }
)

if ($migrationFiles.Count -eq 0) {
    throw "No Flyway migrations found: $migrationDirectoryPath"
}

$builder = New-Object System.Text.StringBuilder
[void]$builder.AppendLine("-- Bill Simulator PostgreSQL 16 baseline")
[void]$builder.AppendLine("-- Target: PostgreSQL 16+")
[void]$builder.AppendLine("-- Creates the isolated bill_simulator schema.")
[void]$builder.AppendLine("-- Generated from Flyway migrations. Do not edit manually.")
[void]$builder.AppendLine("-- Run only against a new schema; use Flyway for existing databases.")
[void]$builder.AppendLine("")
[void]$builder.AppendLine("BEGIN;")
[void]$builder.AppendLine("CREATE SCHEMA IF NOT EXISTS bill_simulator;")
[void]$builder.AppendLine("SET search_path TO bill_simulator;")

foreach ($migrationFile in $migrationFiles) {
    [void]$builder.AppendLine("")
    [void]$builder.AppendLine("-- ============================================================")
    [void]$builder.AppendLine("-- Source: $($migrationFile.Name)")
    [void]$builder.AppendLine("-- ============================================================")
    [void]$builder.AppendLine(
        (Get-Content -LiteralPath $migrationFile.FullName -Raw -Encoding UTF8).TrimEnd()
    )
}

[void]$builder.AppendLine("")
[void]$builder.AppendLine("COMMIT;")
[void]$builder.AppendLine("")
[void]$builder.AppendLine("-- Complete. Configure currentSchema=bill_simulator when connecting.")

$utf8WithoutBom = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllText(
    $outputFilePath,
    $builder.ToString(),
    $utf8WithoutBom
)

Write-Output "Generated $outputFilePath"
Write-Output "Migration count: $($migrationFiles.Count)"
Write-Output "Migration range: $($migrationFiles[0].Name) to $($migrationFiles[-1].Name)"
