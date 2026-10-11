. "$PSScriptRoot\Common.ps1"
$secrets = Read-LocalSecrets
$asciiRoot = Get-AsciiProjectRoot
$clientFile = Join-Path $RuntimeDirectory 'mysql-inspect-client.ini'
@"
[client]
host=127.0.0.1
port=3307
user=campus_app
password=$($secrets.appPassword)
database=campus
"@ | Set-Content -LiteralPath $clientFile -Encoding utf8
$query = @"
SELECT 'mysql_version',VERSION();
SELECT 'business_tables',COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name NOT IN ('flyway_schema_history','academic_write_lock','auth_login_guard');
SELECT 'technical_lock_tables',COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='academic_write_lock';
SELECT 'users',COUNT(*) FROM sys_user;
SELECT 'students',COUNT(*) FROM student;
SELECT 'teachers',COUNT(*) FROM teacher;
SELECT 'majors',COUNT(*) FROM major;
SELECT 'classes',COUNT(*) FROM school_class;
SELECT 'terms',COUNT(*) FROM term;
SELECT 'courses',COUNT(*) FROM course;
SELECT 'offerings',COUNT(*) FROM course_offering;
SELECT 'enrollments',COUNT(*) FROM enrollment;
SELECT 'grades',COUNT(*) FROM grade;
SELECT 'successful_migrations',COUNT(*) FROM flyway_schema_history WHERE success=TRUE;
"@
try {
    & (Join-Path $asciiRoot '.tools\mysql\mysql-8.4.11-winx64\bin\mysql.exe') "--defaults-extra-file=$asciiRoot/.runtime/mysql-inspect-client.ini" --default-character-set=utf8mb4 --batch --skip-column-names "--execute=$query"
    if ($LASTEXITCODE -ne 0) { throw 'Database inspection failed.' }
} finally { Remove-Item -LiteralPath $clientFile }
