# JuryOpt — Plateforme SOA de planification des soutenances de PFE

[![CI](https://github.com/eya-gassab/juryopt-soa/actions/workflows/ci.yml/badge.svg)](https://github.com/eya-gassab/juryopt-soa/actions/workflows/ci.yml)

JuryOpt automatise la gestion et la planification des soutenances de Projets de Fin d'Études (PFE) : contrôle d'éligibilité administrative et académique, gestion des enseignants et créneaux, optimisation sans conflit (salles, jurys et équilibre de charge) et publication officielle avec génération des convocations.

---

## Architecture et services

| Service | Rôle | Techno / Protocole | Port | Base |
|---|---|---|---|---|
| **frontend** | Interface web 5 étapes (Nginx + SPA React) | React 18 / TS / Tailwind | `3000` *(exposé)* | — |
| **api-gateway** | Point d'entrée unique API et Swagger UI | Spring Cloud Gateway (REST) | `8080` *(exposé)* | — |
| **defense-orchestrator-service** | Workflow, demandes, enseignants, créneaux et résilience | Spring Boot (REST) | `8081` *(interne)* | PostgreSQL (`defense_db`) |
| **schedule-optimizer-service** | Composition de jurys, placement glouton et équilibrage | gRPC / HTTP Actuator | `9090` / `8082` *(internes)* | PostgreSQL (`optimizer_db`) |
| **registrar-clearance-service** | Scolarité simulée (crédits, blocages, registre officiel) | SOAP / WSDL | `8083` *(interne)* | PostgreSQL (`registrar_db`) |

```mermaid
flowchart LR
    User([Navigateur]) -->|HTTP :3000| FE[frontend - Nginx]
    FE -->|/api/*| GW[api-gateway :8080]
    GW -->|REST :8081| ORCH[defense-orchestrator-service]
    ORCH -->|gRPC :9090| OPT[schedule-optimizer-service]
    ORCH -->|SOAP :8083| REG[registrar-clearance-service]

    ORCH --- DB1[(defense_db)]
    OPT --- DB2[(optimizer_db)]
    REG --- DB3[(registrar_db)]
```

---

## Démarrage rapide (Docker)

### Prérequis
- Docker et Docker Compose (v2+)
- Ports `3000` et `8080` disponibles

### Lancer toute l'application en une commande

```bash
cp -n .env.example .env
docker compose up -d --build
```

*(Optionnel)* Pré-remplir les 14 enseignants de démonstration (`PROF-01` à `PROF-14`) :

```bash
./docs/demo/seed.sh
```

### Points d'accès
- **Application web JuryOpt :** `http://localhost:3000`
- **Documentation Swagger UI :** `http://localhost:8080/swagger-ui.html`
- **Santé de l'orchestrateur :** `http://localhost:8080/ops/orchestrator/health`

---

## Workflow de l'interface web

L'application guide l'utilisateur en 5 étapes :

1. **Étudiants (`/etudiants`)** : import CSV séquentiel ([etudiants-demo.csv](docs/demo/etudiants-demo.csv)) ou saisie manuelle, verdicts d'éligibilité (`ADMIN_HOLD`, `INSUFFICIENT_CREDITS`, `STUDENT_NOT_FOUND`), revérification des demandes provisoires et suppression.
2. **Enseignants (`/enseignants`)** : création d'enseignants (`PROF-NN`) et gestion des indisponibilités par créneau.
3. **Créneaux (`/creneaux`)** : génération par lot (`dates × horaires × salles`), vue triée et suppression protégée si affecté.
4. **Planning (`/planning`)** : lancement de l'optimiseur gRPC avec courbes SVG rejouées depuis `steps[]` (conflits → `0` et `balanceScore`), grille `créneau × salle`, déplacement manuel (explication des conflits `422`) et simulation de désistement enseignant (`moves[]`).
5. **Publication (`/publication`)** : enregistrement officiel via SOAP (codes `REG-...`) avec reprise idempotente en cas de `503`, convocations imprimables (`@media print`, 1 par page) et export CSV.

---

## Développement local & tests

### Frontend (mode dev avec rechargement à chaud)
Nécessite le backend actif sur `:8080` (Vite proxifie `/api` vers `http://localhost:8080`) :

```bash
cd frontend
npm install
npm run dev          # http://localhost:5173
npm run typecheck    # Vérification TypeScript stricte
npm run build        # Build de production (tsc + vite)
```

### Backend (tests sans Docker)
Les tests unitaires et d'intégration utilisent des bases H2 en mémoire :

```bash
mvn test
```

### Résilience & scénarios avancés
- **Mode dégradé (coupe-circuit Resilience4j)** : arrêter `registrar-clearance-service` (`docker compose stop registrar-clearance-service`) crée des demandes `PROVISIONAL_PENDING_CLEARANCE` revérifiables ensuite, ou permet une reprise idempotente lors de la publication (`503` → *Réessayer*).
- **Scripts et collection Postman :** voir [docs/postman/](docs/postman/) et [docs/docker-run-guide.md](docs/docker-run-guide.md).

---

## Structure du dépôt

```text
juryopt-soa/
├── frontend/                         # Application React 18 + TypeScript + Tailwind + Nginx
├── api-gateway/                      # Passerelle Spring Cloud Gateway (:8080)
├── defense-orchestrator-service/     # Orchestrateur REST, clients gRPC/SOAP et résilience
├── schedule-optimizer-service/       # Moteur d'optimisation et détection de conflits gRPC
├── registrar-clearance-service/      # Service de scolarité et registre officiel SOAP
├── docs/
│   ├── contracts/                    # Contrats OpenAPI, Protobuf et WSDL/XSD
│   ├── demo/                         # seed.sh et etudiants-demo.csv
│   ├── postman/                      # Collection Postman et scripts de scénarios
│   └── docker-run-guide.md           # Guide d'exécution détaillé
├── docker-compose.yml                # Orchestration complète (frontend, 4 services, 3 DB)
├── .env.example                      # Modèle de configuration
└── pom.xml                           # POM parent Maven multi-modules
```

---

## Choix techniques & limites du MVP

- **Interopérabilité SOA hybride :** Nginx `/api` → Spring Cloud Gateway → REST (`orchestrator`), gRPC streaming (`optimizer`), SOAP/WSDL (`registrar`).
- **Database-per-Service :** 3 instances PostgreSQL 16 isolées et contrôle de concurrence optimiste (`@Version`).
- **Frontend léger :** React 18, TypeScript strict, Tailwind CSS (ardoise/indigo, police Inter), TanStack Query et React Router v6 (sans Redux).
- **Sécurité ouverte :** aucune authentification ni gestion des rôles n'est activée dans cette version de démonstration.
