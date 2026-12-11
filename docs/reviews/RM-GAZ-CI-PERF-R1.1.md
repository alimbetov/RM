# RM-GAZ-CI-PERF-R1.1 — measured critical-path baseline

Scope: read-only measurement before CI policy changes. base_dev, Feature Freeze ACTIVE. FAS 106 unchanged. Two successful push SHAs; sample is not a p95 or load benchmark. Data from GitHub Actions REST job/step started_at and completed_at timestamps, UTC, seconds.

| Metric (seconds) | 45aad88a0bf09db0d444a95f51b5cdc28b838aaf | fbfc9f5ebe1417b7f052ba715346a7c47ecd1986 |
|---|---:|---:|
| Exact SHA admission job | 1825 | 2025 |
| Aggregate mandatory results | 1753 | 1930 |
| Domain PG job | 1812 | 1702 |
| Domain Maven PG tests | 1752 | 1642 |
| Domain dependency preflight | 36 | 27 |
| QR full PG job | 1675 | 1388 |
| QR full Maven PG tests | 1645 | 1364 |
| W3 qualification | 598 | 378 |
| Radar F2 PG | 260 | 410 |
| H2 smoke | 221 | 199 |
| T00 PG | 66 | 55 |
| Tasks populated upgrade | 153 | 164 |

Evidence: [Exact 48301205650](https://github.com/alimbetov/RM/actions/runs/48301205650), [Domain 48301205607](https://github.com/alimbetov/RM/actions/runs/48301205607), [QR 48301205503](https://github.com/alimbetov/RM/actions/runs/48301205503), [Exact 48309657385](https://github.com/alimbetov/RM/actions/runs/48309657385), [Domain 48309657375](https://github.com/alimbetov/RM/actions/runs/48309657375), [QR 48309657585](https://github.com/alimbetov/RM/actions/runs/48309657585), [W3 48309658375](https://github.com/alimbetov/RM/actions/runs/48309658375), [Radar 48309657498](https://github.com/alimbetov/RM/actions/runs/48309657498), [T00 48309657029](https://github.com/alimbetov/RM/actions/runs/48309657029), [upgrade 48309657330](https://github.com/alimbetov/RM/actions/runs/48309657330).

On fbfc9f5, Exact job starts 13:13:07, Domain PG starts 13:17:14 (247s later), ends 13:45:36; QR full ends 13:39:20, Exact ends 13:46:52. Domain completion precedes Exact completion by 76s. On 45aad88, Domain ends 12:54:46 and Exact ends 12:55:25 (39s). Two long PG jobs run in parallel; runner cost is additive, wall clock is not. Domain tests are observed critical-path candidate; full proof requires mapping all required dependencies and job queue times. Aggregation/polling takes 95.3–96.1% of exact job runtime, largely waiting on required jobs. Maven preflight measured 27–36s on successful runs; retry robustness matters, cache alone cannot halve wall time.

## Next actions and acceptance

R1.2: inventory cache keys, runner/JDK/Maven versions and preflight 429 recovery; no dependency integrity bypass. R1.3: compare actual testcase identities, profiles, flags, migration provenance, SQL markers, artifact and fail-closed gate consumers before any deduplication. Distinct environments remain distinct proofs. R1.4: existing CI impact shadow stays advisory; no required evidence reuse without approved exact-SHA contract and fallback. R1.5: compare >=3 representative successful full cycles per configuration, include queue, execution and artifact completion, unchanged mandatory non-skipped evidence and negative gate self-tests. Target 10–15 min is an engineering goal, not promised or observed. No workflow/registry/gate changed here.
