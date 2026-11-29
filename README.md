# JuryOpt — Plateforme SOA de planification des soutenances de PFE

[![CI](https://github.com/eya-gassab/juryopt-soa/actions/workflows/ci.yml/badge.svg)](https://github.com/eya-gassab/juryopt-soa/actions/workflows/ci.yml)

JuryOpt automatise la gestion et la planification des soutenances de Projets de Fin d'Études (PFE) au sein d'un établissement universitaire. Le système vérifie automatiquement l'éligibilité administrative et académique des étudiants, répartit les soutenances sur les créneaux et salles disponibles sans conflit de ressources, puis enregistre officiellement le planning validé. L'architecture repose sur des microservices découplés communiquant via REST, gRPC et SOAP derrière une passerelle unique.

---

## Architecture et services

| Service | Rôle | Protocole | Port | Base de données |
|---|---|---|---|---|
| **api-gateway** | Point d'entrée unique, routage des requêtes externes et exposition de la documentation OpenAPI | REST | `8080` *(exposé)* | Aucune |
| **defense-orchestrator-service** | Gestion des demandes de soutenance, des créneaux et orchestration du workflow global | REST | `8081` *(interne)* | PostgreSQL (`defense_db`) |
| **schedule-optimizer-service** | Affectation gloutonne avec échanges locaux et évaluation des conflits de salles/jurys | gRPC / HTTP | `9090` (gRPC), `8082` (Actuator) *(internes)* | PostgreSQL (`optimizer_db`) |
| **registrar-clearance-service** | Simulation de la scolarité : contrôle des crédits, blocages administratifs et registre officiel | SOAP | `8083` *(interne)* | PostgreSQL (`registrar_db`) |

```mermaid
flowchart LR
    Client([Client / Curl / Swagger]) -->|HTTP :8080| GW[api-gateway]
    GW -->|REST :8081| ORCH[defense-orchestrator-service]
    ORCH -->|gRPC :9090| OPT[schedule-optimizer-service]
    ORCH -->|SOAP :8083| REG[registrar-clearance-service]

    ORCH --- DB1[(defense_db)]
    OPT --- DB2[(optimizer_db)]
    REG --- DB3[(registrar_db)]
```

---

## Démarrage rapide

### Prérequis
- Docker et Docker Compose (v2+)
- Ports `8080` disponible sur la machine hôte

### Lancement de la pile complète

1. Créer le fichier de variables d'environnement à partir du modèle :
```bash
cp .env.example .env
```

2. Construire les images et démarrer les 4 microservices ainsi que les 3 bases PostgreSQL :
```bash
docker compose up --build
```

3. Vérifier les points d'accès exposés par la Gateway :
- **Documentation interactive Swagger UI :** `http://localhost:8080/swagger-ui.html`
- **État de santé de l'orchestrateur :** `http://localhost:8080/ops/orchestrator/health`

---

## Scénarios de démonstration (via la Gateway sur `:8080`)

### 1. Créer un créneau et une salle disponibles
```bash
curl -i -X POST http://localhost:8080/api/v1/slots \
  -H "Content-Type: application/json" \
  -d '{
    "slotCode": "2026-06-15_09:00",
    "roomCode": "SALLE-A1",
    "available": true
  }'
```
*(Réponse attendue : `201 Created`)*

### 2. Créer une demande pour un étudiant éligible (`ETU-2026-001`)
```bash
curl -i -X POST http://localhost:8080/api/v1/defenses \
  -H "Content-Type: application/json" \
  -d '{
    "studentMatricule": "ETU-2026-001",
    "studentName": "Amine Ben Salem",
    "projectTitle": "Plateforme SOA de planification des soutenances",
    "supervisorCode": "PROF-01",
    "presidentCode": "PROF-02",
    "rapporteurCode": "PROF-03"
  }'
```
*(Réponse attendue : `201 Created` avec `"status": "ELIGIBLE"`)*

### 3. Tester un étudiant avec blocage administratif (`ETU-2026-006`)
```bash
curl -i -X POST http://localhost:8080/api/v1/defenses \
  -H "Content-Type: application/json" \
  -d '{
    "studentMatricule": "ETU-2026-006",
    "studentName": "Karim Mansouri",
    "projectTitle": "Application mobile de gestion universitaire",
    "supervisorCode": "PROF-04",
    "presidentCode": "PROF-05",
    "rapporteurCode": "PROF-06"
  }'
```
*(Réponse attendue : `422 Unprocessable Entity`)*

### 4. Tester un étudiant avec crédits insuffisants (`ETU-2026-005`)
```bash
curl -i -X POST http://localhost:8080/api/v1/defenses \
  -H "Content-Type: application/json" \
  -d '{
    "studentMatricule": "ETU-2026-005",
    "studentName": "Nour Mejri",
    "projectTitle": "Analyse prédictive des flux IoT",
    "supervisorCode": "PROF-07",
    "presidentCode": "PROF-08",
    "rapporteurCode": "PROF-09"
  }'
```
*(Réponse attendue : `422 Unprocessable Entity`)*

### 5. Tester un matricule inconnu (`ETU-2026-999`)
```bash
curl -i -X POST http://localhost:8080/api/v1/defenses \
  -H "Content-Type: application/json" \
  -d '{
    "studentMatricule": "ETU-2026-999",
    "studentName": "Étudiant Inconnu",
    "projectTitle": "Sujet de test",
    "supervisorCode": "PROF-01",
    "presidentCode": "PROF-02",
    "rapporteurCode": "PROF-03"
  }'
```
*(Réponse attendue : `404 Not Found`)*

### 6. Lancer une optimisation du planning (via gRPC)
```bash
curl -i -X POST http://localhost:8080/api/v1/schedules/optimization-runs
```
*(Réponse attendue : `201 Created` avec un `scheduleId`, par exemple `1`, et `"status": "DRAFT"`)*

### 7. Publier officiellement le planning (via SOAP)
*(Remplacer `1` par le `scheduleId` retourné à l'étape précédente)*
```bash
curl -i -X POST http://localhost:8080/api/v1/schedules/1/publications
```
*(Réponse attendue : `200 OK` avec `"scheduleStatus": "PUBLISHED"` et les codes officiels `REG-...`)*

---

## Démonstration de la résilience (coupe-circuit)

Lorsqu'un service externe tombe en panne, l'orchestrateur bascule en mode dégradé grâce aux coupe-circuits Resilience4j au lieu de bloquer le dépôt des demandes.

1. **Arrêter le service SOAP de scolarité :**
```bash
docker compose stop registrar-clearance-service
```

2. **Créer une demande pendant la panne (avec un matricule non encore utilisé, ex. `ETU-2026-002`) :**
```bash
curl -i -X POST http://localhost:8080/api/v1/defenses \
  -H "Content-Type: application/json" \
  -d '{
    "studentMatricule": "ETU-2026-002",
    "studentName": "Sarra Trabelsi",
    "projectTitle": "Système distribué tolérant aux pannes",
    "supervisorCode": "PROF-01",
    "presidentCode": "PROF-02",
    "rapporteurCode": "PROF-03"
  }'
```
*(Réponse attendue : `201 Created` avec `"status": "PROVISIONAL_PENDING_CLEARANCE"` et note l'`id` retourné, par exemple `2`)*

3. **Redémarrer le service de scolarité :**
```bash
docker compose start registrar-clearance-service
```

4. **Revérifier l'éligibilité de la demande provisoire une fois le service revenu :**
   *(Remplacer `2` par l'`id` de la demande créée à l'étape 2)*
```bash
curl -i -X POST http://localhost:8080/api/v1/defenses/2/clearances
```
*(Réponse attendue : `200 OK` avec `"status": "ELIGIBLE"`)*

---

## Lancer les tests

Les tests unitaires et d'intégration utilisent des bases H2 en mémoire et s'exécutent sans Docker :
```bash
mvn test
```

---

## Structure du dépôt

```text
juryopt-soa/
├── .github/workflows/ci.yml          # Pipeline d'intégration continue GitHub Actions
├── api-gateway/                      # Passerelle Spring Cloud Gateway (port 8080)
├── defense-orchestrator-service/     # Orchestrateur REST, clients gRPC/SOAP et résilience
├── schedule-optimizer-service/       # Moteur d'optimisation et détection de conflits gRPC
├── registrar-clearance-service/      # Service de scolarité et registre officiel SOAP
├── docs/
│   ├── contracts/                    # Contrats d'interface (OpenAPI, Protobuf, WSDL/XSD)
│   ├── postman/                      # Collection Postman et scripts de scénarios
│   └── docker-run-guide.md           # Guide d'exécution détaillé
├── docker-compose.yml                # Orchestration des 4 services et 3 bases PostgreSQL
├── .env.example                      # Modèle de configuration des variables d'environnement
└── pom.xml                           # POM parent multi-modules Maven
```

---

## Choix techniques

- **Spring Cloud Gateway :** Centralise l'accès externe sur le port `8080` et masque la topologie interne des microservices.
- **Orchestration hybride (REST, gRPC, SOAP) :** Illustre l'interopérabilité entre une API publique moderne (REST), un calcul interne performant typé (gRPC) et un système administratif patrimonial (SOAP/WSDL).
- **Database-per-Service (PostgreSQL 16) :** Garantit l'autonomie et l'isolation des données entre l'orchestrateur, l'optimiseur et la scolarité.
- **Resilience4j (Circuit Breaker & Retry) :** Protège l'orchestrateur contre l'indisponibilité de la scolarité ou du moteur d'optimisation via des mécanismes de repli contrôlés.
- **Contrôle de concurrence optimiste (`@Version`) :** Empêche les modifications concurrentes incohérentes sur les demandes et les plannings en base de données.
- **Tests isolés sous H2 :** Permet d'exécuter l'ensemble de la suite de tests rapidement et sans dépendance externe, y compris en CI.

---

## Limites assumées du MVP

- **Absence de gestion dynamique des enseignants :** Les codes enseignants (`PROF-XX`) sont saisis librement et validés uniquement par format et unicité au sein d'un même jury.
- **Couplage temporel lors de la publication :** La publication officielle appelle le service SOAP de manière synchrone pour chaque soutenance du planning.
- **Sécurité ouverte :** Aucune gestion des rôles ni authentification n'est activée sur la passerelle dans cette version de démonstration.

---

## À venir

- Enseignants et disponibilités
- Moteur de composition des jurys
- Interface web
- Authentification