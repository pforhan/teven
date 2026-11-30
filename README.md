# **Teven \- Event Scheduling and Management Application**

<img src="teven.png" alt="Teven Logo" width="15%"/>

## **Project Overview**

Teven is a comprehensive event scheduling and management application designed to streamline the process of organizing events, managing staff, and tracking essential resources. It aims to provide a user-friendly platform for event organizers to efficiently create events, invite and manage staff, handle customer data, and gain insights through reporting. Staff members, in turn, can easily view their assigned events, indicate their availability, and understand their roles.

## **Documentation**

This repository contains the core documentation for the Teven project. As the project evolves, more detailed specifications and guides will be added here.

* Product Requirements Document (PRD):  
  This document outlines the high-level requirements, features, user personas, and functional/non-functional specifications for Teven. It serves as the single source of truth for what Teven aims to achieve.  
  See [the PRD](docs/PRD.md) for details
* Backend Engineering Design Specifications:  
  This document details the proposed backend architecture for Teven, including technology choices (Ktor, Exposed, Kotlin Coroutines), modular structure, and API design principles.  
  See [the backend Eng Design](docs/BACKEND-DESIGN.md) and [API specification](docs/API.md) for more.
* Flutter Conversion Plan:  
  The frontend was rewritten in Flutter (web-first) from the original React SPA. The plan tracks every task, the parity matrix, and decisions made along the way.  
  See [FLUTTER-CONVERT.md](docs/FLUTTER-CONVERT.md) for the task checklist, [FLUTTER-CONVERT-NOTES.md](docs/FLUTTER-CONVERT-NOTES.md) for progress and history, and [the Flutter app README](flutter_app/README.md) for development setup.
* **Future Documents:**  
  * Frontend Design Specifications  
  * Database Schema  
  * Deployment Guide  
  * Testing Strategy  

## **Getting Started**

To get started with the Teven application, you can use Docker Compose to set up and run the backend and database services.

### Prerequisites

* Docker Desktop (or Docker Engine and Docker Compose plugin) installed.

### Running with Docker Compose

The project is configured to run out-of-the-box using default environment variables. For customization, you can create a `.env` file in the project root to override the defaults.

1.  **Set up your environment variables (optional).**

    Create a `.env` file in the root directory by copying the example file:

    ```bash
    cp .env.example .env
    ```

    Modify the `.env` file with your desired database credentials. Any variables set in this file will override the default values in `docker-compose.yml`.

2.  **Build and start the services.**

    Navigate to the root directory of the project and run:

    ```bash
    ./teven up
    ```

    This builds the Flutter web bundle, then builds and starts the services in
    detached mode. Run `./teven help` for all commands.

    Prefer `./teven up` over `docker compose up --build` directly: the Docker
    image copies a **prebuilt** Flutter bundle, so calling Docker without the
    prebuild step can silently package a stale build. `./teven up` always
    rebuilds the bundle first.

3.  Once the services are up and running, the backend API will be accessible at `http://localhost:2022` (or your custom port if you set one).

### Stopping the Services

To stop the running Docker containers, run:

```bash
./teven down
```

To stop and remove the containers, networks, and volumes (for a clean slate), use:

```bash
./teven down -v
```

### Database Configuration

The database connection details are configured via environment variables in the `.env` file. See `.env.example` for a list of all required variables.

Here's a breakdown of the variables:

*   `TEVEN_POSTGRES_DB`: The name of the database for the backend application to use.
*   `TEVEN_POSTGRES_USER`: The username for the database user.
*   `TEVEN_POSTGRES_PASSWORD`: The password for the database user.
*   `TEVEN_BACKEND_PORT`: The external port on your machine that maps to the backend container's port.

### Test Data

To populate the database with test data, you can set the `DEV_MODE` environment variable to `true` in your `.env` file.

```
DEV_MODE=true
```

When this variable is set, the application will be populated with a set of test data on startup, including organizations, users, customers, inventory items, and events. This is useful for development and testing purposes.

## **Frontend**

The frontend is the Flutter app in `flutter_app/` (Dart, Riverpod, go_router),
served by the backend. The conversion from the original React SPA is tracked in
[FLUTTER-CONVERT.md](docs/FLUTTER-CONVERT.md); see its task checklist and progress log
for what is ported and what remains.

### Developing the app

From the repo root:

```bash
./teven up          # build the bundle, then serve from the real backend
./teven up -f       # same, streaming logs in the foreground
./teven up --open   # same, then open it in your browser
```

`./teven dev` runs it with hot reload instead, against a backend you have already
started. Either way the app is served from the same origin as the API, so login
works and you can use the ported screens for real.

```bash
./teven verify          # analyze, format-check, test (Flutter)
./teven verify-backend  # backend unit tests (./gradlew test)
./teven verify-all      # both, backend first
```

All of these need the Flutter SDK, except `verify-backend`, which uses the Gradle
wrapper. The raw commands still work, with one caveat:
**`flutter run -d chrome` on its own will not reach the backend.** The app uses
relative URLs on web, which resolve against the origin that served the page — so
against the Flutter dev server, `/api` returns a 404. It also needs a fixed
`--web-port`, since the dev server otherwise picks a random port that the
backend's CORS allow-list cannot name. `./teven dev` sets both. See
`flutter_app/README.md` for the full flag list.

See [flutter_app/README.md](flutter_app/README.md) for analysis, tests, and code generation commands, [FLUTTER-CONVERT.md](docs/FLUTTER-CONVERT.md) for the full task list, and [FLUTTER-CONVERT-NOTES.md](docs/FLUTTER-CONVERT-NOTES.md) for the progress log.

## **Contributing**

*(This section will contain guidelines for contributing to the Teven project.)*

## **License**

*(This section will specify the licensing information for the Teven project.)*
