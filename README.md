# LewapCloud-Android-Client

Native Android client for [LewapCloud](../LewapCloud), a private, self-hosted
file storage service (Spring Boot backend + vanilla-JS web GUI).

**Status:** scaffold not started yet. See [`AGENTS.md`](AGENTS.md) for the
server API contract, stack decisions, and the TLS trust setup — it is the
primary guide for both humans and AI agents working in this repo.

## Relationship to the server

- Server repo: `../LewapCloud` (sibling directory, attached as the
  `lewapcloud-server` OpenCode reference via `opencode.json`)
- The server is the source of truth for the REST API; `AGENTS.md` §3–§5
  distill it into a client-facing contract and must be kept in sync.

## Prerequisites

- Android Studio (SDK, emulator, build tooling)
- A running LewapCloud server (HTTPS profile recommended):
  `java -jar lewapcloud-backend-1.0.0.jar --spring.profiles.active=https`
