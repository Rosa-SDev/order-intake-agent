# Project Plan

Each phase ends with working, tested code and commits that can be explained line by line.

| Phase | Goal | Done when |
|-------|------|-----------|
| 0. Discovery & design | Understand the process before choosing technology | `00-discovery.md` complete; ADR-0001 and ADR-0002 written |
| 1. Domain & REST API (no AI) | Catalog, stock and orders with deterministic rules | CRUD endpoints, Flyway migrations, unit + integration tests pass |
| 2. LLM extraction | Free text → structured `OrderDraft` | Structured output validated; evaluation set (30–40 synthetic messages) with accuracy report |
| 3. Agent with tools + human approval | Model calls tools; orders stay `DRAFT` until approved | Tools validated with Bean Validation; clarification flow for unknown products; approval endpoint |
| 4. MCP server | Expose read-only tools to MCP clients | Pending orders queryable from an MCP client |
| 5. Delivery | Make it easy to run and evaluate | Docker Compose, GitHub Actions CI, README with diagram, eval results, limitations, demo GIF |

## Planned ADRs

| ADR | Question it answers |
|-----|---------------------|
| 0001 | Where is an LLM justified in this process, and where is it not? |
| 0002 | Why do agent-created orders require human approval? |
| 0003 | Which LLM provider, and how do we keep the system provider-independent? |
| 0004 | How do we evaluate extraction quality and catch regressions? |
