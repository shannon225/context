# CTX-019 Part 2: opt-in window-aware bootstrap proposal

**Status: approved on 22 November 2026.** The [canonical revision 7 plan](uu-ctx-019-bootleak-2.md) incorporates this proposal. The wording below records the proposal presented for approval.

## Result we will implement

An explicitly enabled bootstrap mode will select a requested number of distinct modified target peptides using fixed apex-centered RT schedules, an explicit combined-fraction concurrent-peptide limit, one of two stored-window coverage rules, and deterministic reassignment of entrapments. It will write a separate masked DIA file containing selected original scans. Existing invocations retain current selection, file formats, seed-state fixes and filename-metadata behavior.

### Decisions Ariana has confirmed

| Item | Agreed behavior |
|---|---|
| Concurrent-peptide limit | User supplies the maximum number of simultaneously scheduled target peptides across **all combined fractions**. Count a target once even if a stored window is shared or appears in multiple fractions. Entrapments add no scheduled slots. No K parameter or automatic instrument-model capacity calculation. |
| Two target-eligibility modes | **m1:** precursor and calculated M+1 are inside the same stored mass window. **m1-edge03:** additionally require the precursor to be at least 0.3 m/z from the nearer window edge. Test both; do not require M+2. |
| RT center and width | Use the matched library/DIA-derived RT center supplied by the library. One fixed RT half-width applies to every selected peptide; default remains 0.5 min. Do not shift centers, add per-peptide padding, clamp schedules or widen individual schedules. |
| Peak coverage | Exclude targets whose measured peak start/end extend beyond their fixed schedule. Exclude entries with missing/reversed bounds and those whose library RT is outside valid bounds; invalid-bound and inconsistent-RT exclusions apply to both assay roles. Report exclusions. |
| Entrapment guards and measured peaks | Keep the fixed-interval guard test and additionally test the entrapment’s measured peak against the same buffered target interval and mass window. Reject the candidate when its precursor is in the mass guard and **either** its fixed comparison interval **or** its measured peak overlaps the time guard. Check every target. Do not exclude a candidate solely because its measured peak extends beyond its own fixed comparison interval. |
| Entrapment identity/mass | Same charge as assigned target; modified sequence cannot equal any target or another entrapment; preserve the inclusive ±1000 ppm assignment envelope and closest-first candidate preference. |
| Initial rollout | Opt-in. Existing positional invocations and existing execute calls keep current behavior. |
| Assay totals and data | Requested targets and entrapments per target remain hard totals. Never silently reduce them. Original inputs remain intact. Entrapments never initiate scan copying; their checks only decide candidate eligibility. Do not delete target-derived scans, peaks or intensities because they might contain an entrapment. |

The last confirmation settles the earlier questions about fixed-schedule outliers and exact guard geometry. It does not approve production implementation or the additional recommendations below.

## Recommended details included for approval

1. **Require an explicit concurrency limit and explicit eligibility mode in every new-mode invocation.** There is no universal numerical default or automatic capacity estimate. A value in an example or validation run is a test setting, not an instrument recommendation.
2. **Implement the confirmed entrapment refinement without adding a containment filter.** Use separate diagnostic flags for fixed-interval overlap and measured-peak overlap; report their intersection and total unique excluded candidates without double-counting. A broad peak safely separated from all buffered target data remains eligible even when it extends beyond its own fixed interval. This replaces the earlier proposed blanket entrapment-containment requirement.
3. **Choose one usable stored mass range per target deterministically.** Among windows passing the selected mode and containing at least one recorded MS2 scan within the schedule, choose the greatest minimum precursor-to-edge distance, then lower start, then lower stop. If that same mass range occurs in several fractions, retain matching original scans from those fractions. Do not merge distinct ranges or count the target multiple times. This preserves the prior best-window direction while making ties and GPF duplication explicit.
4. **Use closed intervals.** Touching scheduled endpoints count as concurrent; touching the RT guard counts as overlap; mass guard boundaries are included. Exact M+1 and 0.3 m/z thresholds are inclusive. Any floating-point equality allowance must be tiny, centralized and tested rather than rounding precursor positions or changing scientific thresholds.
5. **Use deterministic, configurable work limits.** Proposed initial engineering settings are 25,000 target-row draws per seed, 100 assignment attempts per seed including the initial attempt, and 200,000 candidate-pair/assignment-edge examinations per attempt. Unlike the earlier prototype edge counter, the proposed matching-work budget includes eligibility construction as well as reassignment traversal. Validate these settings; hitting a limit is an unknown outcome and stops the seed, not a reason to reject a target as infeasible.
6. **Use a fresh explicit output directory for the new mode.** This keeps both eligibility comparisons separate and preserves existing outputs. It introduces no overwrite-policy change to the existing mode. Preserve established assay/DIA/assignment basenames and columns within each directory, with an additional run-summary file only for the new mode.

## Proposed command line

The existing 2–7 positional arguments remain the existing-mode syntax. Supplying `--window-mode` selects a new named-option route with the same two required input paths. Mixed extra positional arguments are rejected with a clear instruction to use the named options. This avoids silently ignoring the existing `mz-half-window` argument, which does not define stored windows in the new mode.

```sh
java -jar context.jar bootstrap library.elib acquisition.dia \
  --window-mode m1 \
  --max-concurrent-peptides 20 \
  --seeds 3 \
  --peptides 101 \
  --rt-half-window-min 0.5 \
  --entrapments-per-target 3 \
  --output-directory results/m1
```

Run the same command with `--window-mode m1-edge03` and `--output-directory results/m1-edge03` for the second mode. **20 is illustrative**, not a proposed instrument limit. Selecting a mode enables fixed target schedules, concurrency, validity exclusions, both entrapment separation checks and reassignment together.

| New-mode option | Proposed requirement/default |
|---|---|
| `--window-mode` | Required: `m1` or `m1-edge03`; this is the opt-in switch |
| `--max-concurrent-peptides` | Required positive integer; combined fractions only |
| `--seeds` | Positive integer; default 1; runs seeds 1 through this value |
| `--peptides` | Positive requested total per seed; default 100 |
| `--rt-half-window-min` | Positive finite minutes on each side; default 0.5 |
| `--entrapments-per-target` | Nonnegative integer; default 1; 0 means targets only |
| `--output-directory` | Required fresh output directory; separate directories for comparisons |
| `--max-target-draws` | Positive integer; proposed engineering default 25000 |
| `--max-assignment-attempts` | Positive integer; proposed engineering default 100, including initial attempt |
| `--max-matching-work` | Positive integer; proposed engineering default 200000 per attempt |

The 0.3 m/z mode threshold and 0.25 min / 0.25 m/z guards are fixed and recorded for this version; do not introduce additional tuning flags in the first implementation. Unknown/duplicate flags, missing values and new-mode-only flags without a mode are errors. Validate before creating assay files. These option names are proposals, not current CLI features.

## Exact scheduling, eligibility and separation

Store time in seconds internally. For an entry with library center `r` seconds and configured half-width `h` minutes, its schedule is `[r - 60h, r + 60h]`. Read the supplied center; do not infer a new apex or introduce RT alignment. Validate raw measured start/stop before constructing any normalizing range. Reject missing, nonfinite, reversed or nonpositive-width peak intervals, and centers outside the valid measured peak. For targets, require the observed peak to lie completely within the fixed schedule; do not repair it by widening or shifting. For entrapments, the same apex-centered interval is a comparison interval and output metadata, not an extraction schedule. Their valid measured peaks may extend outside it; apply the additional measured-peak separation check below instead of a containment exclusion.

For charge `z > 0` and precursor `m`, M+1 is `m + 1.00335/z`. A candidate target needs one actual stored window `[L,U]` containing both values. Mode `m1-edge03` also requires `min(m-L,U-m) >= 0.3`. This is stored-window geometry for both high- and nominal-resolution data; it does not require observing a separate resolved M+1 peak or establish physical transmission through demultiplexed bins.

Across all selected targets, the number of active fixed intervals must not exceed `maxConcurrentPeptides` at any time. Starts are processed before ends at equal timestamps. Fractions and shared mass windows never reduce this peptide count. Continue each seed's existing random stream when trying another target; do not sample uniformly from a deduplicated peptide list or change the random generator.

For a selected target with schedule `[a,b]` and chosen mass range `[L,U]`, define:

- Time guard: `[a-15 seconds, b+15 seconds]`.
- Mass guard: `[L-0.25 m/z, U+0.25 m/z]`.
- Reject an entrapment candidate if its precursor lies in the mass guard and **either** its full fixed comparison interval **or** its measured peak overlaps the time guard, for **any** target. Equality is overlap under the proposed endpoint convention. A measured peak extending beyond the candidate’s own interval is not an exclusion by itself.

Example: target schedule 29.5–30.5 min and stored window 499–501 m/z produce guards 29.25–30.75 min and 498.75–501.25 m/z. A candidate centered at 30.9 min with ±0.5 min has interval 30.4–31.4 and is rejected when its precursor is in that mass guard. The candidate's artificial m/z half-window is not used in this new mass test. The assigned-target 1000 ppm requirement is a separate check.

Additional examples with the same target guards: an entrapment centered at 31.30 min has fixed interval 30.80–31.80, which clears the 30.75-min time guard, but a measured peak at 30.45–31.40 overlaps it and rejects that candidate when its precursor is in the mass guard. Conversely, a candidate centered at 35.00 min with interval 34.50–35.50 and measured peak 34.20–35.20 clears both time tests and remains eligible despite not fitting its own fixed interval, subject to charge, mass, identity and all-other-target checks.

These tests choose **control peptides**, not scans to remove. For a fixed target set, chosen windows and schedules, changing the entrapment assignments must not change copied scan IDs, timestamps, spectra or intensities. Do not initiate extraction around an entrapment, prune a target scan because of an entrapment, or subtract individual peaks from retained spectra. Whole target-derived spectra retain their original background signal. The chosen geometric guards and measured boundaries are not proof of absence of every possible interfering ion.

M+1/edge tests apply to selected **targets**; do not require an entrapment to pass target-window placement rules. Both roles use target-library entries, never `decoyentries`. Modified-sequence uniqueness uses the existing accurate notation independent of charge; the associated selected charge remains explicit. Recompute entrapment eligibility against the entire current target set after any target replacement. Do not reuse an eligibility cache from a different target set.

## Data flow and concrete code changes

1. **Parse options without changing the existing route.** Extend `src/main/java/org/searlelab/context/io/TargetedBootstrapperCLI.java` with explicit route selection and strict named-option validation. Add a small immutable `BootstrapOptions` carrying mode, required count, fixed guards and work limits. Keep the existing `execute(...)` signature; use an overload/options path for the new mode. Reuse current setup and output writers rather than a second independent bootstrapper implementation.
2. **Load row-level eligibility metadata.** Add a narrow Context-side metadata helper (for example `BootstrapLibraryMetadata`) around `LibraryFile`'s target-row loading and its public JDBC connection. Retain one metadata record per original row with raw RT start/stop and null validity, accurate modified-sequence identity, charge, m/z and center. Retain raw observed extents for the entrapment overlap test without requiring containment in its fixed interval. Validate count/order/identity against loaded entries using the same row grouping; do not collapse duplicate precursor rows or assume `getSpectrumIndex()` is a unique library-row key. A mixed-table/duplicate-row fixture must establish the mapping before selection work proceeds. Close statements/connections/library temporary copies with the existing resource conventions.
3. **Read actual windows and scan metadata once.** Add a small package-private `FixedWindowGrid` helper. Reuse `EncyclopeDIAFile.getRanges()` for inventory and `getScanSummaries(...)` for actual double-valued lower/upper edges, fraction and timestamps without loading every spectrum blob. Index windows and sorted MS2 timestamps for fast target admission. `Range` keys are not sufficient for exact window identity because the dependency uses float endpoints and tolerant equality. Verify the older IL2A schema through the pinned reader; any needed fallback is a small read-only Context metadata query, not a dependency upgrade.
4. **Admit targets into fixed schedules.** Extend `TargetedBootstrapper` new-mode selection using precomputed static exclusion reasons, deterministic best-window choice and a sweep over selected target intervals for combined concurrency. Keep the full requested target count and seed stream. A concurrency rejection can become admissible after target replacement, so do not globally blacklist it merely for failing an earlier target set. Store chosen windows in a small internal target record; adapt to the existing `IsolationWindow` output structure rather than changing unrelated consumers of that class.
5. **Assign entrapments with bounded reassignment.** Reuse `candidatesInWindow` and existing charge/mass/notation rules; apply both fixed-comparison-interval and measured-peak guards against every target, and build the complete eligible candidate set within ±1000 ppm in stable nearest-m/z order (ties: lower m/z, then original library order). Use a local deterministic augmenting-path matcher, unit-tested independently, without a new graph dependency. Candidate enumeration and reassignment share the matching-work budget. Do not truncate a graph and call the resulting failure demonstrated infeasibility. If a fully searched target set has no complete assignment, replace deterministically identified unfilled targets and continue the same stream; this is greedy target-set search, not proof about all possible target sets.
6. **Mask using the selected actual windows.** Add a new-mode writer overload/filter to retain original MS2 scans matching the chosen stored mass range and closed RT schedule, with correct fraction identity and source scan deduplication. Keep applicable MS1 copying and filename-only metadata behavior. Do not apply the old centered `mz-half-window` filter in this path, alter recorded window edges, initiate scan copying for entrapments or synthesize sampling points. Entrapment identities/peaks must never enter the writer’s scan-removal logic: no target scan or intensity is deleted to remove entrapment signal. Reuse the existing reader and output serializers.
7. **Write auditable summaries.** Preserve `_assay.txt` and `_entrapment_assignments.tsv` columns and identities. Add a new-mode summary with selected mode/options, combined peak concurrency, actual window/recorded-scan diagnostics, exclusion counts by role/reason (including fixed-interval versus measured-peak overlaps and their intersection), candidate draws, assignment attempts/work, requested versus assigned totals and explicit status. Build each seed's outputs in staging and publish only a complete seed; keep a failure summary without a partial assay labeled successful. A multi-seed invocation reports failure if any seed fails while retaining completed seeds and their statuses.

### Pinned APIs verified while preparing the proposal

Current artifacts are EncyclopeDIA 6.9.23 (`06534c08…9087d`) and msrawjava-core-nolice 26.7.31 (`612674ca…7fb4`), read from the repository's jars. Java 17 `javap` confirms `LibraryFile.getAllEntries(false, ...)`, `LibraryFile.getConnection()`, `ChromatogramLibraryEntry.getRtRange()`, `EncyclopeDIAFile.getRanges/getScanSummaries/getStripes`, and scan lower/upper edges, timestamps and fraction getters.

Two details justify the narrow metadata adapter: `getAllEntries` can return plain `LibraryEntry` when chromatogram data is absent, and `Range(float,float)` automatically swaps reversed endpoints. Therefore a normalized `getRtRange()` cannot establish whether the **stored** boundaries were reversed or missing. Validate original database columns/nulls first, using the existing public connection; preserve per-row identity/order in a tested adapter. No upstream API, artifact or dependency change is proposed. Existing scratch generator/matcher/window-reader code supplies test cases and reference behavior, not code to copy wholesale into production.

## Matching and selection outcomes

| Outcome | Meaning and action |
|---|---|
| `COMPLETE` | Exact requested targets and entrapments, all checks passed; publish the seed's outputs |
| `NO_COMPLETE_MATCHING_FOR_TARGET_SET` | Complete eligible-graph search proved no full assignment for the current fixed target set; record it and try deterministic target replacements within remaining effort |
| `SEARCH_LIMIT_REACHED` | Candidate-graph/assignment work limit reached; stop the seed, preserve diagnostics, do not reject/replace targets on this basis |
| `TARGET_SEARCH_LIMIT_REACHED` | Draw/assignment-attempt limits or greedy target-search exhaustion; stop without claiming library-wide impossibility |

Invalid arguments, unreadable/schema-invalid files and broken invariants are errors with causes, not biological detection labels. Only simple necessary input facts, such as fewer valid distinct sequences than requested, may be described as proven input insufficiency. Otherwise unsuccessful target-set search remains unknown. Do not silently lower targets, entrapments or the concurrency requirement.

## Validation and implementation order

Keep stable task IDs. Proposed refinements to the existing pending tasks are tracked in TASKS.md and require this handoff approval; earlier task completions and logs remain historical.

| Task | Work and meaningful checks |
|---|---|
| **015** | Approve this proposed r7 specification/checklist; adopt it into the single canonical plan only at the approval handoff |
| **016** | Options/CLI route, raw metadata and window API tests, fixed RT schedules, exclusions and combined-peptide cap. Check old-mode equivalence; missing/null/reversed bounds; duplicate rows; exact schedule boundaries; same-window targets; cross-fraction overlaps |
| **017** | Confirmed guard rule and deterministic bounded reassignment. Check fixed-interval overlap, measured-only overlap and broad-but-separated acceptance examples; touching/outside guard edges; every-target checks; same charge, 1000 ppm endpoints and sequence uniqueness; greedy-fails/reassignment-succeeds graph; complete failure versus budget exhaustion; no target rejection on budget exhaustion |
| **018** | Both M+1 modes and selected-window masking integration. Check charge-dependent isotope spacing, exactly 0.3 m/z, overlapping/GPF windows and tie rules; actual retained scan identity/times/fractions; immutable inputs; entrapments never initiate scan copying and never prune target-derived scans/intensities; identical target-mask output with different valid entrapment assignments; old/new API routes |
| **023** | Final README/CLI usage, examples, units/defaults, summaries, backward compatibility, meaningful errors and rerun/output rules |
| **019** | Focused JUnit 4 tests, fixture integration, paired representative comparison, Java 17 full `-Ppackage verify`, diff check and measured limits |
| **020–022** | Until Useful review/corrections, unique final Report with complete task/log history, then Ariana's final acceptance; no acceptance or Git action inferred from test success |

Representative comparison proposal: **24 main cases** = four matched dataset/library pairings × two modes × seeds 1–3, at 101 targets, ±0.5 min, three entrapments and combined limit 20. These are explicit test settings. Then **12 stress cases** = cd8 and HeLa 2 m/z × two modes × seeds 1–3, at 500 targets, ±2 min, three entrapments and limit 20, using bounded work. Report noncompletion honestly. Do not rerun or reinterpret the historical 252-case comparison as this new experiment. Within each pairing, use identical seeds/options and original candidate-row order; accepted targets may differ because eligibility differs.

Report eligible precursor and distinct-sequence counts, missing/reversed/inconsistent exclusions, target-only fixed-coverage exclusions, entrapment fixed-interval/observed-peak overlaps and their intersection separately, successful exact assay totals, combined peak demand, entrapment fills, stored scans inside peaks, observed-peak/retained-scan entrapment overlap, runtime, peak memory and every failure reason. Include a baseline mode reproducibility comparison using the existing fixture and nine saved baseline scenarios. Tests of serializing outputs must verify established accurate modified-sequence notation and CTX-020 row matching without adding columns or changing scoring.

### Acceptance criteria for the proposed mode

- The old invocation/API route remains behaviorally equivalent to the current working tree, including approved seed and filename changes.
- Both explicit modes work, require a user-provided positive concurrent-peptide limit and report the chosen settings; no K parameter or model-derived numerical default appears.
- Every selected target has one fixed schedule containing its valid observed peak and a selected window satisfying the chosen M+1/edge rule with recorded MS2 coverage.
- Combined-fraction target concurrency never exceeds the supplied count, including equal-time endpoints and targets sharing windows.
- Entrapments pass both confirmed separation checks against all targets; broad-but-separated peaks remain eligible. No entrapment fixed-containment exclusion is introduced. Identities/charges/mass limits remain valid, totals are exact, and reassignment/budget behavior is reproducible.
- New-mode masking is determined only by selected targets, chosen windows and fixed schedules. Different eligible entrapment assignments produce the same target-derived scan set and intensities. No scans or peaks are removed to eliminate entrapment signal; input data remain unchanged.
- Eligibility/test summaries identify excluded populations and uncertain failures. Scored, identified, physically transmitted and adequately sampled are never treated as interchangeable.
- Required focused/integration/full verification and Until Useful results are recorded with failures/skips named. Ariana's final acceptance remains separate.

## Alternatives and limits

A single default window mode is simpler, but explicit selection makes the two requested modes unambiguous. Making window-aware behavior the default now would change existing assays, so the opt-in route is recommended. General max flow and a dependency upgrade are unnecessary for the current fixed entrapment quota; a local matcher has sufficient scope. Automatic instrument-derived limits and density-preferring target selection remain outside this proposal. The chosen guards and stored-window rules do not validate physical isotope transmission, improved identification, real PRM throughput or FDR calibration.

**Approval requested:** adopt this specification and revised pending checklist as the r7 handoff, incorporating the confirmed entrapment measured-peak refinement and scan-preservation rule, with deterministic best-window selection, new named CLI route/output directory, endpoint rules and proposed configurable work limits. The numerical concurrency value remains a required runtime input. No production implementation, canonical-plan adoption, commit or push is authorized merely by creating this proposal.
