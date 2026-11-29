#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"

teachers=(
  "PROF-01|Sami Trabelsi|sami.trabelsi@fsm-demo.example"
  "PROF-02|Amira Ben Ali|amira.benali@fsm-demo.example"
  "PROF-03|Karim Gharbi|karim.gharbi@fsm-demo.example"
  "PROF-04|Leila Mansouri|leila.mansouri@fsm-demo.example"
  "PROF-05|Youssef Haddad|youssef.haddad@fsm-demo.example"
  "PROF-06|Nadia Mejri|nadia.mejri@fsm-demo.example"
  "PROF-07|Mehdi Kacem|mehdi.kacem@fsm-demo.example"
  "PROF-08|Salma Chaabane|salma.chaabane@fsm-demo.example"
  "PROF-09|Walid Jlassi|walid.jlassi@fsm-demo.example"
  "PROF-10|Ines Bouazizi|ines.bouazizi@fsm-demo.example"
  "PROF-11|Anis Khelifi|anis.khelifi@fsm-demo.example"
  "PROF-12|Houda Rezgui|houda.rezgui@fsm-demo.example"
  "PROF-13|Tarek Sassi|tarek.sassi@fsm-demo.example"
  "PROF-14|Mariem Ayari|mariem.ayari@fsm-demo.example"
)

for entry in "${teachers[@]}"; do
  IFS='|' read -r code full_name email <<< "$entry"

  payload=$(cat <<EOF
{"code":"$code","fullName":"$full_name","email":"$email"}
EOF
)

  status_code=$(curl -s -o /dev/null -w "%{http_code}" \
    -X POST "$BASE_URL/api/v1/teachers" \
    -H "Content-Type: application/json" \
    -d "$payload")

  if [[ "$status_code" == "201" ]]; then
    echo "$code ($full_name) -> HTTP $status_code (créé)"
  elif [[ "$status_code" == "409" ]]; then
    echo "$code ($full_name) -> HTTP $status_code (déjà présent)"
  else
    echo "$code ($full_name) -> HTTP $status_code (inattendu)" >&2
    exit 1
  fi
done