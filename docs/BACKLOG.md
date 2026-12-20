# Deferred work

- Before deployment, select an Armenia hosting provider and shared-inbox mail service for [ADR 0001](adr/0001-stack.md).
- Confirm the [proposed frontend launch targets](frontend/README.md#acceptance).
- Revisit which editorial changes require an audit history and which fields to retain.

## Armenia restore rehearsal

Before F8, agree on the backup schedule and rehearse a PostgreSQL backup and restore into an isolated environment in
Armenia under [ADR 0001](adr/0001-stack.md). Record the procedure, source revision and environment, dump size, backup
duration and restore duration in [release readiness issue #19](https://github.com/starterset/43/issues/19).

- Compare owner, image, variant, payload and language metadata row counts. Verify byte lengths and SHA-256 digests
  against the source. Decode restored images and check for orphans and invalid owner or variant references.
- Exercise restored public covers and figures, private draft previews and withdrawn URLs. Verify publication
  restrictions and unchanged historical inquiry snapshot reads.
- Record results and unresolved gaps with
  the [frontend acceptance evidence](frontend/README.md#media-evidence-before-f8).
