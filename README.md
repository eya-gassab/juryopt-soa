# JuryOpt — Plateforme SOA de planification des soutenances de PFE

[![CI](https://github.com/eya-gassab/juryopt-soa/actions/workflows/ci.yml/badge.svg)](https://github.com/eya-gassab/juryopt-soa/actions/workflows/ci.yml)

**JuryOpt automatise toute la chaîne d'organisation des soutenances de Projets de Fin d'Études** : vérification d'éligibilité auprès de la scolarité, composition automatique des jurys, placement sans conflit des soutenances (salles, enseignants, indisponibilités), équilibrage de la charge, puis publication officielle avec convocations imprimables.

Le tout repose sur une **architecture orientée services hybride** : REST, gRPC (streaming) et SOAP/WSDL, avec une base de données par service et des mécanismes de résilience.

---

## Fonctionnalités clés

### 1. Éligibilité contrôlée par la scolarité (SOAP)
- Chaque demande de soutenance est vérifiée auprès du service de scolarité (`VerifyStudentEligibility`) : crédits obtenus vs requis, blocage administratif, étudiant inconnu.
- Verdicts explicites dans l'interface : `ADMIN_HOLD`, `INSUFFICIENT_CREDITS`, `STUDENT_NOT_FOUND`.
- Les fautes SOAP typées (`StudentNotFoundFault`, `AcademicIneligibilityFault`, `DuplicateRegistrationFault`) sont converties en erreurs métier REST claires.

### 2. Moteur de planification sans conflit (`JuryPlanner`)
Moteur en Java pur (sans Spring ni gRPC), exposé par le service d'optimisation.
- **Composition automatique des jurys** : président et rapporteur choisis parmi les enseignants disponibles les moins chargés ; les membres déjà imposés ne sont jamais remplacés.
- **Placement** : la soutenance la plus contrainte d'abord, retour arrière borné (40 tentatives, 2 000 étapes chacune, budget de 2 s), graines fixes pour un **résultat reproductible**.
- **Équilibrage de charge** en 3 passes (remplacement direct, remplacement en chaîne, déplacement + remplacement) ; le score est l'écart-type de la charge par enseignant.
- **Garanties** : aucune salle ni aucun enseignant en double sur un créneau, aucune indisponibilité violée, trois membres de jury distincts.
- **Replanification stable** : lors d'un recalcul, les soutenances encore valides ne bougent pas et l'équilibrage est désactivé pour ne pas modifier des jurys déjà annoncés.
- **Échecs expliqués** : « créneaux insuffisants », « l'enseignant X n'a aucun créneau disponible », « aucun créneau ne permet un jury complet pour la demande Y ».

### 3. Optimisation en streaming (gRPC)
- `OptimizeSchedule` diffuse la progression (placement, composition des jurys, passes d'équilibrage, résultat final) ; l'interface rejoue les courbes de **conflits → 0** et de **score d'équilibre**.
- `EvaluateSchedule` détecte les conflits d'un planning proposé (double réservation de salle ou d'enseignant) ; il alimente le **déplacement manuel** avec explication des conflits (HTTP `422`).
- Chaque exécution est historisée dans la base de l'optimiseur (`optimization_runs`).

### 4. Résilience (Resilience4j)
| Appel | Protection | Comportement dégradé |
|---|---|---|
| Vérification SOAP | Retry (2 tentatives, backoff exponentiel) + coupe-circuit (fenêtre de 4 appels, seuil 50 %, 15 s ouvert) | La demande passe en `PROVISIONAL_PENDING_CLEARANCE` et peut être **revérifiée** plus tard |
| Optimisation gRPC | Délai limite (5 s par défaut) + coupe-circuit | Placement séquentiel de secours ; le planning est marqué `UNOPTIMIZED_FALLBACK` |
| Enregistrement officiel SOAP | Retry + coupe-circuit | Erreur `503` claire, **reprise idempotente** à la publication |

### 5. Publication idempotente
- L'enregistrement officiel renvoie un code `REG-<année>-<numéro>`.
- Si le registre signale un doublon cohérent avec la soutenance, elle est marquée publiée avec le code existant ; une publication interrompue peut donc être relancée sans risque.
- Les soutenances déjà publiées sont signalées comme reprises.

### 6. Interface web en 5 étapes
1. **Étudiants** (`/etudiants`) : import CSV séquentiel ou saisie manuelle, verdicts d'éligibilité, revérification des demandes provisoires, suppression.
2. **Enseignants** (`/enseignants`) : création (`PROF-NN`) et indisponibilités par créneau.
3. **Créneaux** (`/creneaux`) : génération par lot (dates × horaires × salles), vue triée, suppression protégée si le créneau est affecté.
4. **Planning** (`/planning`) : lancement de l'optimiseur, courbes SVG, grille créneau × salle, déplacement manuel avec explication des conflits, simulation du désistement d'un enseignant.
5. **Publication** (`/publication`) : enregistrement officiel, convocations imprimables (1 par page), export CSV.

---

## Architecture

| Service | Rôle | Technologie / protocole | Port | Base |
|---|---|---|---|---|
| **frontend** | Interface web (SPA servie par Nginx) | React 18, TypeScript, Tailwind, TanStack Query, React Router v6 | `3000` *(exposé)* | — |
| **api-gateway** | Point d'entrée unique, Swagger UI, santé | Spring Cloud Gateway | `8080` *(exposé)* | — |
| **defense-orchestrator-service** | Workflow, demandes, enseignants, créneaux, résilience | Spring Boot (REST), clients gRPC et SOAP | `8081` *(interne)* | PostgreSQL `defense_db` |
| **schedule-optimizer-service** | Composition de jurys, placement, équilibrage, détection de conflits | gRPC (+ Actuator) | `9090` gRPC / `8082` HTTP *(internes)* | PostgreSQL `optimizer_db` |
| **registrar-clearance-service** | Scolarité simulée : crédits, blocages, registre officiel | SOAP / WSDL | `8083` *(interne)* | PostgreSQL `registrar_db` |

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

### Cycle de vie d'une demande

```text
PROVISIONAL_PENDING_CLEARANCE ──(revérification)──► ELIGIBLE ──(optimisation)──► SCHEDULED ──(publication)──► PUBLISHED
```

Un planning passe par les états `DRAFT` (ou `UNOPTIMIZED_FALLBACK` si l'optimiseur était indisponible) puis `PUBLISHED`.

### API REST (via la passerelle, préfixe `/api/v1`)

| Ressource | Opérations principales |
|---|---|
| `/defenses` | création avec vérification d'éligibilité, consultation, modification, suppression, `POST /{id}/clearances` (revérification), `PUT /{id}/assignment` (déplacement manuel) |
| `/teachers` | création, consultation, `/{code}/unavailabilities` (ajout, liste, suppression) |
| `/slots` | `POST /batches` (génération par lot), liste, `DELETE /{id}` |
| `/schedules` | `POST /optimization-runs`, `POST /evaluations`, `POST /{id}/publications`, liste |

Contrats complets dans [`docs/contracts/`](docs/contracts/) : OpenAPI, `optimizer.proto`, `registrar.wsdl`, `registrar.xsd`.

---

## Démarrage rapide (Docker)

**Prérequis :** Docker et Docker Compose v2+, ports `3000` et `8080` libres.

```bash
cp -n .env.example .env        # puis adapter POSTGRES_PASSWORD
docker compose up -d --build
./docs/demo/seed.sh            # crée les 14 enseignants de démo (PROF-01 à PROF-14)
```

> Le seed des enseignants n'est pas automatique : sans lui, l'optimisation d'une demande au jury incomplet est refusée (« aucun enseignant enregistré »).

| Accès | URL |
|---|---|
| Application web | `http://localhost:3000` |
| Swagger UI | `http://localhost:8080/swagger-ui.html` |
| Santé de l'orchestrateur | `http://localhost:8080/ops/orchestrator/health` |

### Données de démonstration
- **Scolarité** : 30 étudiants `ETU-2026-001` à `ETU-2026-030` préchargés, dont des cas de blocage administratif et de crédits insuffisants.
- **Étudiants à importer** : [`docs/demo/etudiants-demo.csv`](docs/demo/etudiants-demo.csv) (10 soutenances avec encadrant, président et rapporteur).
- **Enseignants** : [`docs/demo/seed.sh`](docs/demo/seed.sh).

### Scénario de démonstration conseillé
1. Importer le CSV et observer les verdicts d'éligibilité.
2. Déclarer une indisponibilité pour un enseignant, générer les créneaux.
3. Lancer l'optimisation : courbes de conflits et d'équilibre, grille du planning.
4. Déplacer une soutenance sur un créneau en conflit (explication `422`), simuler le désistement d'un enseignant.
5. Arrêter la scolarité (`docker compose stop registrar-clearance-service`), ajouter un étudiant (demande provisoire), relancer le service et revérifier.
6. Publier, imprimer les convocations, exporter le CSV, puis republier pour montrer l'idempotence.

---

## Développement et tests

### Backend (Java 17, Maven)
```bash
mvn test        # tests unitaires et d'intégration, bases H2 en mémoire (sans Docker)
mvn verify      # même commande que la CI
```
Environ 167 méthodes de test : orchestrateur (services, contrôleurs, résilience des clients SOAP et gRPC), optimiseur (planificateur, évaluateur de conflits, service gRPC en processus), scolarité (point d'accès SOAP) et passerelle (routes).

### Frontend
```bash
cd frontend
npm install
npm run dev          # http://localhost:5173 (proxy /api vers localhost:8080)
npm run typecheck    # TypeScript strict
npm run build        # tsc + vite build
```

### Scénarios avancés
- Scripts et collection Postman : [`docs/postman/`](docs/postman/) (`rest-scenarios.sh`, `integration-resilience-scenarios.sh`, `juryopt-demo.postman_collection.json`).
- Guide d'exécution détaillé : [`docs/docker-run-guide.md`](docs/docker-run-guide.md).

---

## Structure du dépôt

```text
juryopt-soa/
├── frontend/                         # React 18 + TypeScript + Tailwind + Nginx
├── api-gateway/                      # Spring Cloud Gateway (:8080)
├── defense-orchestrator-service/     # Orchestrateur REST, clients gRPC/SOAP, résilience
├── schedule-optimizer-service/       # JuryPlanner, détection de conflits, serveur gRPC
├── registrar-clearance-service/      # Scolarité et registre officiel (SOAP)
├── docs/
│   ├── contracts/                    # OpenAPI, Protobuf, WSDL/XSD
│   ├── demo/                         # seed.sh, etudiants-demo.csv
│   ├── postman/                      # Collection et scripts de scénarios
│   └── docker-run-guide.md
├── docker-compose.yml                # frontend, passerelle, 3 services, 3 bases
├── .env.example
└── pom.xml                           # POM parent Maven multi-modules
```

---

## Choix techniques

- **SOA hybride contract-first** : REST (orchestrateur), gRPC en streaming (optimiseur), SOAP/WSDL (scolarité) ; les types SOAP côté client sont générés depuis le XSD.
- **Une base par service** : trois instances PostgreSQL 16 isolées.
- **Démarrage ordonné** : contrôles de santé et `depends_on: service_healthy` dans Compose ; conteneurs Java exécutés avec un utilisateur non root.
- **Frontend léger** : sans Redux, état serveur géré par TanStack Query.

## Limites actuelles (MVP)

- **Aucune authentification ni gestion des rôles.**
- Le mot de passe de base de données a une valeur par défaut dans les `application.yml` (écrasée par `.env` sous Docker) ; le schéma est géré par `ddl-auto: update`, sans outil de migration.
- Pas de contrôle de concurrence optimiste (`@Version`) : les modifications simultanées ne sont pas détectées.
- Les contrats `optimizer.proto` et `registrar.xsd` sont copiés dans plusieurs modules et dans `docs/contracts/` : à garder synchronisés.
- La CI exécute `mvn verify` uniquement (pas de build ni de test du frontend).
- Le service de scolarité est une simulation.

## Pistes d'évolution
Authentification (JWT/Keycloak), migrations Flyway, verrouillage optimiste, tests frontend et build frontend en CI, source unique pour les contrats.
