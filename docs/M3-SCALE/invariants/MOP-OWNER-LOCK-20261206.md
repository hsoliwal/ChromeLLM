<!-- SPDX-License-Identifier: Apache-2.0 -->
# Machine-Oriented Programming — owner lock 2026-12-06

Status: OWNER_RATIFIED_LOCKED_INTENT. Implementation qualification: separately evidenced; HOLD until applicable gates pass.

MOP is the paradigm. M3Scale is its constitution and scaffolding protocol. FLLDCIM is its recursive execution and transformation protocol. Contracts contain mutation; catalogs accumulate knowledge; proof governs evolution. Code becomes protocol.

Authority document SHA-256: `e63ace4b4d59de8a81b7f9188bfea6b206119a3aec6869a186bae3502a0fb577`

| Law | Binding requirement |
|---|---|
| MOP-R01 Scaffolding | Inventory repository/system -> project -> module -> package/interface -> file -> declaration -> cohesive semantic atom. Every artifact has an explicit owning boundary. |
| MOP-R02 Atomization | Expose useful contract-bearing semantic atoms, not arbitrary tiny methods; private/static extraction is conditional on preserved observable effects; NO_SAFE_EXTRACTION is valid. |
| MOP-R03 Composition | Higher-level methods should compose named, admitted atoms and patterns while preserving control, data, effects, errors, order, identity, ownership and dispatch. Composition is not necessarily purity. |
| MOP-R04 Sealed contract | Implementation may undergo arbitrarily many individually valid transformations, only within the declared and continuously verified observational contract. Signatures alone are insufficient. |
| MOP-R05 Parallel frontier | Candidate preparation on immutable pinned input can parallelize only for disjoint writes and compatible shared-effect/dependency assumptions; bounded deterministic sharding, serial per-file refinements. |
| MOP-R06 Dependency closure | Resolve imports, symbols, calls, interfaces, overrides, resources, reflection, JNI, serialization and external effects; unresolved obligations HOLD the affected scope. Cross-boundary changes reopen downward inventory. |
| MOP-R07 Fingerprints | Keep content SHA-256, lexical normalization, ordered AST structure, normalized logic, contract, effects, dependency, SimHash, proof and hierarchical root identities distinct. Matching hashes or similarity discover candidates, never prove general equivalence. |
| MOP-R08 Patternization | Map recurring semantics to existing versioned algorithm/pattern/role catalogs, source-bound annotations or sidecars, Javadoc, recognizers, templates and tests. Unknowns remain typed residue, not invented patterns or presumed defects. |
| MOP-R09 Recompression | Revalidate verified atoms -> file -> package/interface/caller closure -> module -> project/reactor -> repository/product; raw cyclic graphs are not DAGs. Child proof never implies parent proof. |
| MOP-R10 Serial truth | Candidates never certify themselves; exact diff -> lint -> compile -> configured tests -> required runtime -> independent proof review and serial, freshness-checked host promotion. No silent merge/delete/rename, stale receipt, hidden replay, or verification-order inversion. |
| MOP-R11 Mechanical learning | Repeatedly resolved semantic residue is a candidate for an existing or new admitted deterministic operator; discover lawful FOSS and existing owners first; preserve independent oracles, rights, failures and provenance. |
| MOP-R12 Self-hosting | Run bounded deterministic passes on the substrate itself, with independently immutable baseline/oracles. Record fixed point or explicit typed exclusion/unknown and never infer global closure from a fixture. |

Preserve the stricter incumbent canon, licenses, public API, external behavior, ABI, build and excluded scopes. Inventory before mutation; documentation before code; no root writes, no silent delete/move/merge; proposal-first unless explicitly authorized. No worker or model may promote its own candidate. File identity and similarity are not semantic equivalence. Apply only bounded deterministic passes, with pre/post hashes, ordered proof, persistent logs and explicit HOLD on unresolved obligations. This document records intent; it does not itself enforce CI or authorize source mutation, default-branch merge, or canon replacement.
