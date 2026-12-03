#!/bin/bash

cd "$(dirname "$0")" || exit 1

export HMS_DB_URL="jdbc:postgresql://localhost:5432/hms_cmd_manual"
export HMS_DB_USERNAME="careplus_app"
export HMS_CLINIC_DEMO="true"

echo "Checking PostgreSQL connection..."

if ! pg_isready -h localhost -p 5432; then
    echo "ERROR: PostgreSQL is not running."
    exit 1
fi

read -r -s -p "Enter PostgreSQL password: " HMS_DB_PASSWORD
echo
export HMS_DB_PASSWORD

if ! PGPASSWORD="$HMS_DB_PASSWORD" psql \
    -h localhost -p 5432 -U postgres \
    -d hms_cmd_manual -w \
    -c "SELECT current_database();"; then
    echo "ERROR: Database authentication failed."
    exit 1
fi

echo "Starting CarePlus Hospital Management System..."

mvn clean compile exec:java
