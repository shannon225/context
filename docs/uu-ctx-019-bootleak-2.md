# CTX-019 — Bootleak 2.0 canonical plan, revision 7

Ariana approved the concrete Part 2 specification and checklist in chat on 2026-11-22 at CTX019-015. Revision 7 governs the opt-in Part 2 implementation. The approved revision 6 text and earlier revisions follow for history and Part 1 context.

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

## Approved implementation details

1. **Require an explicit concurrency limit and explicit eligibility mode in every new-mode invocation.** There is no universal numerical default or automatic capacity estimate. A value in an example or validation run is a test setting, not an instrument recommendation.
2. **Implement the confirmed entrapment refinement without adding a containment filter.** Use separate diagnostic flags for fixed-interval overlap and measured-peak overlap; report their intersection and total unique excluded candidates without double-counting. A broad peak safely separated from all buffered target data remains eligible even when it extends beyond its own fixed interval. This replaces the earlier proposed blanket entrapment-containment requirement.
3. **Choose one usable stored mass range per target deterministically.** Among windows passing the selected mode and containing at least one recorded MS2 scan within the schedule, choose the greatest minimum precursor-to-edge distance, then lower start, then lower stop. If that same mass range occurs in several fractions, retain matching original scans from those fractions. Do not merge distinct ranges or count the target multiple times. This preserves the prior best-window direction while making ties and GPF duplication explicit.
4. **Use closed intervals.** Touching scheduled endpoints count as concurrent; touching the RT guard counts as overlap; mass guard boundaries are included. Exact M+1 and 0.3 m/z thresholds are inclusive. Any floating-point equality allowance must be tiny, centralized and tested rather than rounding precursor positions or changing scientific thresholds.
5. **Use deterministic, configurable work limits.** Initial engineering settings are 25,000 target-row draws per seed, 100 assignment attempts per seed including the initial attempt, and 200,000 candidate-pair/assignment-edge examinations per attempt. Unlike the earlier prototype edge counter, the proposed matching-work budget includes eligibility construction as well as reassignment traversal. Validate these settings; hitting a limit is an unknown outcome and stops the seed, not a reason to reject a target as infeasible.
6. **Use a fresh explicit output directory for the new mode.** This keeps both eligibility comparisons separate and preserves existing outputs. It introduces no overwrite-policy change to the existing mode. Preserve established assay/DIA/assignment basenames and columns within each directory, with an additional run-summary file only for the new mode.

## Command line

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
| `--max-target-draws` | Positive integer; engineering default 25000 |
| `--max-assignment-attempts` | Positive integer; engineering default 100, including initial attempt |
| `--max-matching-work` | Positive integer; engineering default 200000 per attempt |

The 0.3 m/z mode threshold and 0.25 min / 0.25 m/z guards are fixed and recorded for this version; do not introduce additional tuning flags in the first implementation. Unknown/duplicate flags, missing values and new-mode-only flags without a mode are errors. Validate before creating assay files.

## Exact scheduling, eligibility and separation

Store time in seconds internally. For an entry with library center `r` seconds and configured half-width `h` minutes, its schedule is `[r - 60h, r + 60h]`. Read the supplied center; do not infer a new apex or introduce RT alignment. Validate raw measured start/stop before constructing any normalizing range. Reject missing, nonfinite, reversed or nonpositive-width peak intervals, and centers outside the valid measured peak. For targets, require the observed peak to lie completely within the fixed schedule; do not repair it by widening or shifting. For entrapments, the same apex-centered interval is a comparison interval and output metadata, not an extraction schedule. Their valid measured peaks may extend outside it; apply the additional measured-peak separation check below instead of a containment exclusion.

For charge `z > 0` and precursor `m`, M+1 is `m + 1.00335/z`. A candidate target needs one actual stored window `[L,U]` containing both values. Mode `m1-edge03` also requires `min(m-L,U-m) >= 0.3`. This is stored-window geometry for both high- and nominal-resolution data; it does not require observing a separate resolved M+1 peak or establish physical transmission through demultiplexed bins.

Across all selected targets, the number of active fixed intervals must not exceed `maxConcurrentPeptides` at any time. Starts are processed before ends at equal timestamps. Fractions and shared mass windows never reduce this peptide count. Continue each seed's existing random stream when trying another target; do not sample uniformly from a deduplicated peptide list or change the random generator.

For a selected target with schedule `[a,b]` and chosen mass range `[L,U]`, define:

- Time guard: `[a-15 seconds, b+15 seconds]`.
- Mass guard: `[L-0.25 m/z, U+0.25 m/z]`.
- Reject an entrapment candidate if its precursor lies in the mass guard and **either** its full fixed comparison interval **or** its measured peak overlaps the time guard, for **any** target. Equality is overlap under the closed endpoint convention. A measured peak extending beyond the candidate’s own interval is not an exclusion by itself.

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

The approved checklist and implementation log are in [TASKS.md](../TASKS.md#ctx-019--bootleak-20).

| Task | Work and meaningful checks |
|---|---|
| **015** | Approve this proposed r7 specification/checklist; adopt it into the single canonical plan only at the approval handoff |
| **016** | Options/CLI route, raw metadata and window API tests, fixed RT schedules, exclusions and combined-peptide cap. Check old-mode equivalence; missing/null/reversed bounds; duplicate rows; exact schedule boundaries; same-window targets; cross-fraction overlaps |
| **017** | Confirmed guard rule and deterministic bounded reassignment. Check fixed-interval overlap, measured-only overlap and broad-but-separated acceptance examples; touching/outside guard edges; every-target checks; same charge, 1000 ppm endpoints and sequence uniqueness; greedy-fails/reassignment-succeeds graph; complete failure versus budget exhaustion; no target rejection on budget exhaustion |
| **018** | Both M+1 modes and selected-window masking integration. Check charge-dependent isotope spacing, exactly 0.3 m/z, overlapping/GPF windows and tie rules; actual retained scan identity/times/fractions; immutable inputs; entrapments never initiate scan copying and never prune target-derived scans/intensities; identical target-mask output with different valid entrapment assignments; old/new API routes |
| **023** | Final README/CLI usage, examples, units/defaults, summaries, backward compatibility, meaningful errors and rerun/output rules |
| **019** | Focused JUnit 4 tests, fixture integration, paired representative comparison, Java 17 full `-Ppackage verify`, diff check and measured limits |
| **020–022** | Until Useful review/corrections, unique final Report with complete task/log history, then Ariana's final acceptance; no acceptance or Git action inferred from test success |

Representative comparison: **24 main cases** = four matched dataset/library pairings × two modes × seeds 1–3, at 101 targets, ±0.5 min, three entrapments and combined limit 20. These are explicit test settings. Then **12 stress cases** = cd8 and HeLa 2 m/z × two modes × seeds 1–3, at 500 targets, ±2 min, three entrapments and limit 20, using bounded work. Report noncompletion honestly. Do not rerun or reinterpret the historical 252-case comparison as this new experiment. Within each pairing, use identical seeds/options and original candidate-row order; accepted targets may differ because eligibility differs.

Report eligible precursor and distinct-sequence counts, missing/reversed/inconsistent exclusions, target-only fixed-coverage exclusions, entrapment fixed-interval/observed-peak overlaps and their intersection separately, successful exact assay totals, combined peak demand, entrapment fills, stored scans inside peaks, observed-peak/retained-scan entrapment overlap, runtime, peak memory and every failure reason. Include a baseline mode reproducibility comparison using the existing fixture and nine saved baseline scenarios. Tests of serializing outputs must verify established accurate modified-sequence notation and CTX-020 row matching without adding columns or changing scoring.

### Acceptance criteria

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


---

# CTX-019 — Bootleak 2.0 canonical plan, revision 6 (amends approved revisions 2 through 5)

- **Current synchronization (2026-11-22):** the Google guide and slide deck now include revisions 4 through 6 and corrected pilot evidence. Older per-revision synchronization notes below describe their historical state. Results and update map: docs/ctx019-r6-review-corrections.md.

- **Revision 6 status: review corrections approved by Ariana on 2026-11-22** ("I think I agree with all of the points that you make. Go ahead and get started on those changes!"). This authorizes the pilot corrections, explicit matching outcomes, combined feasibility comparison, and evidence/document synchronization below. Numerical defaults and Part 2 Java implementation remain at CTX019-015.

- **Revision 5 status: one amendment approved by Ariana on 2026-11-22** (she reviewed the draft text, asked for the IL2A pairing and the entrapment rules to be added, then approved it), listed under "Revision 5 amendment" below. Everything else in revisions 2 to 4 stays in force. The Google guide has not been updated for revisions 4 or 5.

- **Revision 4 status: one amendment approved by Ariana on 2026-11-22** ("Let's add it to the plan… Once its added to the checklist/ plan, go ahead and implement"), listed under "Revision 4 amendment" below. Everything else in revisions 2 and 3 stays in force. The Google guide has not been updated for revision 4.

- **Revision 3 status: three amendments approved by Ariana on 2026-11-21** ("let's add those three ammendments to r3"), listed under "Revision 3 amendments" below; they were proposed after comparing `ctx020` with `bootleak2`. Everything else in revision 2 stays in force.
- **Revision 2 status: approved by Ariana on 2026-11-14; frozen for implementation/review.** Approved together with guide r1 and the revised checklist. The initial r2 execution scope was CTX019-001 through CTX019-003; Part 2 parameters retain their separate decision checkpoint.
- Google implementation record: https://docs.google.com/document/d/1VT-sY1rvrERuoMl1OY4to79TicAT01Rtq8mheJy0B04/edit — approved guide r1, 2026-11-14 (Docs revision ID `AHj4eMSZJhcv9hz96icJcBkelR7Fv2FIiTKssi-YM4ew1Y3pQFjERwnRf-mcQMWuIKj5BxfwRL1qbjksHt1WI_IXZmc3f1rZiSkIwfs-44Q`).
- Checklist and log: `TASKS.md`, section "CTX-019 — Bootleak 2.0".
- Branch: `bootleak2`, created 2026-11-13 from `ariana/scoring` at `7d0f5240411e8177db4744bcc6500166f9e5255a` (includes the BOOTLEAK fixes).
- Dependencies, unchanged: EncyclopeDIA 6.9.23 and msrawjava-core-nolice 26.7.31 (from `pom.xml`); Java 17; JUnit 4.

## Revision 3 amendments (2026-11-21)

Source: read-only comparison of `origin/ctx020` (`836bbd5`) with `bootleak2` (`e3a3746`); evidence and limits are in the `TASKS.md` log for 2026-11-21. CTX-020 scores assay targets, entrapments and matched decoys over the whole acquired run and keeps the bootstrapper's RT windows as metadata; it adds no scans to the masked `.dia`. Part 2's requirement that target RT intervals cover observed peak bounds therefore still stands.

1. **Pilot scoring-policy conditions and detections (CTX019-014).** Every pilot yield or "targets with no MS2" count names its scoring policy: the scheduled-window policy or CTX-020's full-gradient policy. Where CTX-020 output exists (merged `ctx020` code), use `<base>_assay.detections.tsv` (DETECTED / NOT_DETECTED / NO_REFERENCE) to count assay rows with no applicable MS2. Yields from the two policies are not pooled or compared as if they were the same measurement.
2. **Entrapment separation against observed bounds (CTX019-014/015).** Under full-gradient scoring an entrapment is scored on any retained scan at its m/z, so entrapment signal in retained scans matters more. The pilot evaluates the existing RT-separation rule against each entrapment's observed peak bounds (not only library RT plus a half-window) and against retained-scan overlap with the target windows, and reports how many entrapments would change status. This is a measurement, not a pass/fail promise. Ariana decides at CTX019-015 whether and how the rule changes; no rule change is approved by this amendment.
3. **Notation and duplicate-key tests (CTX019-017).** Tests for the reassignment step show that a reassigned entrapment keeps the bootstrapper's unique accurate modified-sequence notation (for example N-terminal acetylation written after residue 1, as `AminoAcidConstants`/`getAccuratePeptideModSeq` produce it), that no peptide-plus-charge key repeats within an assay, and that `_assay.txt` and `_entrapment_assignments.tsv` columns are unchanged. This preserves CTX-020's row matching.

## Revision 4 amendment (2026-11-22)

Source: a reproducibility rerun of two finished pilot configurations (log entry 2026-11-22 in `TASKS.md`). Assay and assignment files were byte-identical, but each masked `.dia` differed in 5 bytes: unused space on the `metadata` table page held the absolute path of the input `.dia` (`TargetedBootstrapper.writeMaskedFile` calls `maskedFile.setFileName(rawFile.getName(), null, rawFile.getAbsolutePath())`), so runs from differently named folders differ and the files carry the user's local directory.

4. **File-name-only location metadata (CTX019-025).** The masked `.dia` must store only the input file's name, never its directory path: the third argument of that `setFileName` call becomes `rawFile.getName()`. Nothing else changes: selection, assay, assignment and log output, CLI and formats.
   - **Compatibility:** assay `.txt` and `_entrapment_assignments.tsv` outputs are unchanged. Masked `.dia` table contents are unchanged except for the stored location text, so the earlier promise of byte-identical outputs for seeds without replacements no longer holds for masked `.dia` file bytes. Existing outputs made before this change stay valid and are not regenerated.
   - **Not in scope:** the live `filelocation` metadata row copied from the input file's own metadata (for example the original acquisition path), and SQLite page-level behavior inside msrawjava.
   - **Tests:** a JUnit 4 test runs the bootstrapper in a temporary folder whose name is a unique marker and asserts the masked `.dia` bytes contain neither the marker nor the absolute directory path; it must fail on the old code and pass on the new. A real-data check generates the same seeds from two differently named folders and compares the masked `.dia` files byte for byte.

## Revision 5 amendment (2026-11-22): fixed-window target eligibility and concurrency

Source: Ariana's observation that the cd8 pilot treats every target as one concurrent slot and ignores m/z, which behaves like a per-target sliding (centred) isolation window, while the acquisitions use fixed, non-overlapping windows. In cd8, 51 contiguous 2 m/z windows per fraction; median target 0.45 m/z from its window centre; M+1 inside the window for 79% (z = 2) and 87% (z = 3), M+2 for 53% and 71%. The current masked-file rule keeps every window that contains the target, so edge targets are still counted.

5. **Fixed-window eligibility and concurrency (read-only pilot, before CTX019-015; tasks CTX019-026 to 029).**
   - **Principle (Ariana, 2026-11-22): the acquisition's own empirical windows are the windowing scheme.** The program reads the isolation-window grid from the acquisition (window edges, GPF fractions, revisit time), treats those windows as fixed, and never draws a theoretical window around a target. The assay's targets are drawn only from precursors those empirical windows can actually isolate.
   - **Existing m/z half-window parameter (proposed handling, to be confirmed at CTX019-015):** today the CLI's `mz-half-window` (default 1.0) is a theoretical window layered on the file's windows: a scan is kept only if its window centre is within that distance of the target, and the entrapment RT-separation range (default 11 m/z) is built from it. In the new mode the file's windows decide, and the parameter stays only so existing invocations and outputs keep working; whether it also stays in force alongside the new mode is decided at CTX019-015. The new behavior is intended to sit alongside the current behavior, not replace it; whether it becomes the default is also decided at CTX019-015.
   - A library precursor is **usable as a target** only if it sits in one fixed window with M+1 (and, as a separate rung, M+2) inside that window and an acceptable distance from the window edge. Edge-distance thresholds are reported as a sweep, not chosen. The transmission criterion is a graded heuristic, not an exact test (isolation edges are not perfectly sharp, and low-resolution data cannot confirm M+1 directly), so results are reported as full, partial or no isotope transmission rather than a hard cut-off. Entries whose library RT lies outside their observed bounds stay excluded from both roles (earlier decision).
   - **Entrapment peptides can never be targets,** and **an entrapment peptide cannot be shared among targets:** each entrapment is assigned to at most one target in an assay, so the target and entrapment roles stay disjoint and no entrapment serves two targets. This is the current bootstrapper rule (a candidate must not be a target or an entrapment already used in that seed) and it stays in force in any window-aware selection and in any later reassignment step. Targets are chosen from the usable pool; entrapments are chosen from library precursors that are not targets and not already used.
   - Several targets may share a window. Concurrency is reported three ways: concurrent targets, concurrent distinct windows (scans per cycle) and maximum targets per window. A "one target per window at a time" rule is not adopted (Ariana's choice).
   - First data: HeLa, the two matched HeLa comparison points (`astral_2mz_hela.dia` with `astral_2mz_hela.dia.elib`, and `astral_hela_1mz_gpf.dia` with `astral_1mz_hela.elib`) (Ariana, 2026-11-22: the two cross pairings are dropped), plus a third pairing, the ion-trap (Stellar LIT) acquisition `IL2A_GPFDIA_0combined.dia` (about 3.27 GB, in Downloads) with `IL2_and_IL15_Combo.elib` (59,658 entries, 33,720 at z = 2 and 25,938 at z = 3; 872 with library RT outside observed bounds; older schema without a decoyentries table). The IL2A file has 6 GPF fractions of 49 contiguous 2.001 m/z windows (294 windows, 400.43–998.70 m/z, about 75 min, MS2 gap about 29 ms, per-window revisit 1.6–3.0 s, older schema 0.6.0 without a fractions table) and a 2 m/z uncovered strip at each of the 5 fraction boundaries (498.48–500.48, 598.52–600.52, 698.57–700.57, 798.61–800.61, 898.66–900.66); a precursor in a strip has no window and is not usable (the library has none there). Only the measured 1 m/z and 2 m/z schemes are compared; no hypothetical window sizes for now. Astral libraries stay as supplied (earlier decision). Feature files are not needed for this stage.
   - The cd8 numbers remain the "per-target sliding" baseline and are not discarded. Every number names its scoring policy; random draws are Python draws, not the production random generator.
   - This subsumes Part 2's free "centering / isotope-margin" item: the window grid defines a usable target. Part 2 parameters and any product-code change remain pending Ariana's decision at CTX019-015.
   - Read-only: no input file, bootstrapper code or output changes.


## Revision 6 amendment (2026-11-22): pilot correctness and interpretable feasibility

Source: Codex review of the guide, slides, local plan, scripts and library data, followed by Ariana's explicit agreement and instruction to implement the review changes. This amendment is adopted at the handoff before the correction loop; prior revisions and historical logs remain intact.

6. **Correct the evidence before choosing Part 2 defaults (CTX019-030 to 032).**
   - Use the production accurate modified-sequence identity for uniqueness, independent of charge. Random library-row draws reject sequences already selected rather than counting different charges as distinct targets. Preserve precursor-row pool counts, and also report distinct sequence counts.
   - Correct the scratch LCG to the pinned Java signed-overflow and signed-remainder behavior. Validate boundary states and baseline target/entrapment selections against Java; bounded random sampling is not evidence of statistical seed independence.
   - Report concurrent targets, pooled distinct windows and per-fraction distinct windows separately. Pooled counts describe a hypothetical single combined fixed-window assay; per-fraction counts describe separate GPF injections. Precursor-centered PRM uses target scan events, whereas deliberately shared fixed windows use distinct scan events. No unit/default is selected by this amendment.
   - Separate projected PRM K (measured DIA gaps and assumed overhead) from available recorded scans. Count actual scans inside each precursor's observed bounds, including fractions and window identity. Masking cannot create additional recorded sampling points.
   - M+1/M+2 are effective-window coverage diagnostics, not measured transmission or identification. Demultiplexed sub-windows must not be interpreted as the original physical quadrupole aperture. Retain M+1 as a candidate setting; no hard default is approved without signal/scoring evidence.
   - Bounded matching reports COMPLETE, NO_COMPLETE_MATCHING_FOR_TARGET_SET, or SEARCH_LIMIT_REACHED, with work/budget and unmatched counts. Only a completed exhaustive eligible-graph search can support the second outcome. Budget exhaustion stops the scenario without silently rejecting/replacing targets. Failed greedy target selection and replacement/round limits are search failures, not proof that no library-wide assay exists.
   - Complete a reproducible production-generator selection comparison with RT-bound exclusion, capacity, M+1 diagnostics and nearest-first versus reassignment. Preserve requested target/trap totals; validate uniqueness, all eligibility conditions, RT coverage and final assignment counts. Numerical settings are sensitivity cases, not production defaults. Include retained-scan/entrapment overlap checks; no claim of improved scores or calibrated FDR follows from geometry.
   - Synchronize current status and conclusions across TASKS.md, pilot READMEs/evidence report, Google guide and slides while preserving historical work. CTX019-014 and 028 retain their historical completion entries; this corrective work is tracked explicitly rather than treated as already validated.

## Intent

1. **Part 1 — independent seeds (confirmed scope).** Every bootstrap seed draws all of its targets, initial and replacement, from its own random stream.
2. **Part 2 — acquisition-aware assay selection (proposed).** Estimate a defensible target concurrency limit, fill target slots up to that limit, and reassign entrapments across targets before rejecting a target. Centered m/z placement and RT intervals covering observed peptide peak bounds are feasibility constraints to measure before choosing defaults. Do not assume every proposed constraint will be enabled in production.

## Current behavior (verified 2026-11-13 on `7d0f524`)

- `TargetedBootstrapper.selectTargets(numberOfPeptides, aaConstants, i, entries, …, excludedTargetSequences)` sets `randomValue = 1 + i` (`TargetedBootstrapper.java:110`). It then advances the value with EncyclopeDIA's `RandomGenerator.randomInt` (an LCG: `(x·1103515245 + 12345) mod 2^32`, then `rem 2^31−1`) and picks `Math.abs(randomValue) % entries.size()`.
- `selectMask` calls `selectTargets(…, i = seed, …)` for the initial draw. For replacement round *r* it calls `selectTargets(…, i = seed + r, …)` (`:406`). So round *r* of seed *s* restarts the stream at `s + r + 1`, which is the initial starting point of seed *s + r*. Seeds that need replacements therefore reuse another seed's draws.
- Replacement happens when `selectDecoys` cannot find `trapsPerTarget` eligible entrapments within 1000 ppm for a target. The target is then logged as "Only found k of n requested entrapment peptides for target …", rejected, and replaced.
- `writeMaskedFile` copies a target's MS2 scans when the scan's isolation window contains the target m/z (`getStripes(mz, rtStart, rtStop)`: `IsolationWindowLower <= mz <= IsolationWindowUpper` and `ScanStartTime` between the bounds, in seconds) and the scan's precursor m/z is within ±`halfWindowWidthMz` of the target (`:484–491`). Where in the window the target sits is not checked.
- `selectTargets` has no caller outside `TargetedBootstrapper`.

## Populations and identities

- Bootstrap targets are selected from the library's `entries` (target) table and become the **reference** peptides of the simulated assay; their MS2 and MS1 scans are copied into the masked `.dia`. The pinned EncyclopeDIA 6.9.23 `getAllEntries(false, ...)` SQL selects from `entries`, not `decoyentries`; the boolean controls sqrt intensity. Verify this population boundary in the pilot and a mixed-table test library.
- Entrapments are also drawn from target-library precursors near each reference's m/z, but their data is deliberately not copied. Any detection of one is a known false discovery. Library search decoys in `decoyentries` are a separate population and must not be considered for either role.
- Target identity is `LibraryEntry.getAccuratePeptideModSeq(aaConstants)` (modified sequence). Charge is kept but does not count toward uniqueness, so one sequence appears at most once per seed. Current entrapment eligibility uses same charge, ±10→1000 ppm widening, and RT/m/z separation, then commits the closest candidates first. Part 2 preserves eligibility but proposes reassignment across targets instead of closest-first commitment.
- Nondeterminism: none expected. The LCG is deterministic, and the `HashSet<Integer>` of drawn indices iterates deterministically for `Integer` keys. Seeds are the integers 1…`maxSeed` from the CLI.

## Part 1 — seed independence

### Change
- `selectTargets` replaces its `int i` parameter with a one-element `int[] randomState`. It reads the current value from `randomState[0]`, advances it with `RandomGenerator.randomInt` exactly as today, and writes the last value back before returning, including on the exception path.
- `selectMask` creates `int[] randomState = {1 + seed}` once per seed. It passes the array to the initial call and to every replacement call, and stops passing `i + replacementRound`.
- Nothing else changes: entrapment search, masking, file writing, log text, CLI.

### Compatibility
- **Unchanged:** seeds whose initial targets all get entrapments (no replacement round) draw the same indices in the same order, so their `_assay.dia`, `_assay.txt` and `_entrapment_assignments.tsv` stay identical.
- **Changed:** seeds with at least one replacement round get different replacement targets, and therefore different entrapments, from the first replacement onward.
- Older outputs that had a replacement round can be identified by "Only found … entrapment peptides" lines in their logs. Regenerate them if they are used as independent replicates.
- CLI syntax, file names, columns and formats are unchanged.

### Tests (JUnit 4, `TargetedBootstrapperTest`)
1. **Forced-replacement regression test.** A synthetic library built with the existing `entry(...)` helper, in which some drawn targets have no same-charge candidate within 1000 ppm, so seed 1 needs a replacement round.
   - Assert that seed 1's replacement targets are not taken from seed 2's starting stream (seed 2's initial targets from `selectMask` on the same library). Where it is practical, assert the property rather than one exact random sequence.
   - Must fail on the current code and pass on the fix. Check by stashing only `TargetedBootstrapper.java`, then restoring it.
2. **Multi-round test.** A seed that needs two or more replacement rounds keeps advancing one stream: no round restarts at `1 + seed` or at another seed's start, and the requested number of targets is still met.
3. **No-replacement equivalence.** On a library or fixture where no replacement occurs, the targets per seed are unchanged before and after the fix (compared with a baseline captured before the change).
4. **Existing tests.** The 10 existing tests still pass, including the IL2/IL15 fixture integration test and `multipleSeedsLeaveNoTemporaryLibraryCopies`.
5. **Error paths unchanged.** Requesting more targets than library entries still throws `IllegalArgumentException`, and running out of unique peptides still throws `IllegalStateException`.

### Before/after evidence (log only)
- A scratch harness in ignored `tmp/ctx019/` runs `execute` on the IL2/IL15 fixtures for seeds 1–3 before and after the change. It compares `_assay.txt`, `_entrapment_assignments.tsv`, the selection log lines, and the masked `.dia` SQLite table contents.
- It also reports, per seed, whether a replacement round occurred and how many targets each pair of seeds shares.
- Known limitation from BOOTLEAK: this fixture's masked files hold few or no fragment spectra, so masked-file equivalence is weak evidence. The fixture may also need no replacements at all. Record what actually happened.

### Documentation
- `README.md`, "Simulated assays with `bootstrap`": one or two sentences saying each seed draws from its own random stream, replacements continue that stream, and outputs that had replacement rounds before this change differ.

## Part 2 — acquisition-aware target and entrapment selection

### 2a. Read-only feasibility study on Ariana's data

- Inputs, read only: `/Users/arianashannon/Documents/Playground_for_Context/ctx019/library_cd8.elib`, `cd8_2mz_gpf.dia`, and `mus_musculus_reviewed_uniprot.fasta`. The FASTA's role in this study is provenance/compatibility; the schedule and matching analysis can use the `.elib` and `.dia` without a FASTA search. Record file hashes, software version and query parameters. Do not copy the 1.7 GB `.dia` or publish these files.
- Ariana confirmed on 2026-11-14 that `.elib` `RTInSecondsStart/Stop` are observed peak boundaries. The supplied `.elib` has 99,147 `entries`, no `decoyentries`, and populated ordered bounds for every entry. The library RT lies within those bounds for 98,336 entries; 358 have RT before start, 453 after stop. Ariana chose to exclude these 811 entries from **both** reference-target and entrapment selection for this implementation. This is an eligibility policy, not evidence that their identifications are wrong; the entry RT may be a corrected or otherwise distinct RT coordinate. Record the excluded count for each input library and fail clearly if too few eligible precursors remain. Restrict the pilot to `entries`; verify with a mixed-table fixture that `decoyentries` are excluded.
- Inspect actual MS2 isolation window lower/upper bounds, width, overlap, scan cadence and retention-time coverage in the `.dia`. Ariana reports 4 m/z overlapping/staggered acquisition windows that deconvolve to effective 2 m/z windows, 2 m/z non-overlapping windows, and possible 1 or 2 m/z GPF windows; verify the supplied file's actual layout rather than assuming one pattern. For each potential target, calculate center offset and nearer-edge distance in each containing window, M+1/M+2 coverage, and available MS2 scan count across its proposed RT interval. Compare with the existing masked-file behavior. GPF or staggered windows may make a target's best window depend on cycle.
- Plot target-only concurrency for the existing symmetric schedule and for a schedule that covers observed RT start/stop. Entrapments are library challenges, **not physical PRM measurements** and do not consume target slots. Report peak and distribution of concurrency, target yield, interval lengths, edge cases and how these vary by m/z and RT.
- Estimate capacity from acquisition timing when possible: require a chosen minimum points per chromatographic peak, giving a maximum cycle time `T_cycle,max = peak_width / points_required`; then derive an approximate target-slot limit `K = floor((T_cycle,max - T_other) / T_MS2)`. State which peak-width statistic, scan time, overhead and safety margin were used. For rough total-target estimates, use the peptide elution span rather than the full gradient; Ariana notes that elution often starts 3–7 min after gradient start and ends 3–7 min before gradient completion. Measure this span in the supplied run rather than hardcoding a margin. The DIA scan cadence is evidence for the simulation, not an automatic PRM instrument-capacity guarantee. If timing data are insufficient, compare a sensitivity range of user-supplied `K` values and leave the default undecided. Never infer `K` solely from library size or the observed 14-target peak in the example assay.
- Compare feasible target count and entrapment fill rate under baseline selection, a capacity rule alone, and capacity plus centering and observed-bound coverage. Report failures and runtime/memory, including sparse RT–m/z regions, narrow/long peaks, overlapping windows, and demanding trap ratios. This pilot is read-only; it does not change bootstrapper outputs.

### 2b. Decision round and implementation boundary

- Present the pilot evidence and a recommendation. Ariana decides the capacity rule/default and whether it is user-configurable; center tolerance or isotope margin and whether centering is default; handling of missing or reversed bounds in other libraries; and whether target spreading in sparse RT/m/z regions warrants a later experiment. Observed bounds and exclusion from both roles when a library RT falls outside them are already decided. Record remaining decisions in the guide and `TASKS.md` before changing scientific behavior. If the data show that the proposed rules cannot be supported, revise the plan/checklist for approval.
- The core selection proposal, once parameters are approved: keep `numberOfPeptides` as a hard requested total; exclude `entries` whose library RT falls outside their observed peak bounds from both assay roles; draw remaining candidates deterministically from each seed's stream and continue trying eligible candidates until the total is reached; admit a target only if its scheduled RT interval fits the concurrency limit at every overlapping time; score/choose a feasible m/z window according to the approved centering rule; then assign `trapsPerTarget` distinct eligible entrapments to all admitted targets with bipartite matching (augmenting paths or max flow). Compute each target–entrapment eligibility against the **entire selected target set** using the existing charge, m/z, RT-separation and identity rules. Reassign already chosen entrapments along an augmenting path before declaring a new target infeasible. If no complete assignment exists, try another target or backtrack according to a bounded, deterministic policy; fail clearly if the requested total cannot be reached; never silently reduce the requested total or trap ratio. Active preference for underfilled RT or m/z regions is a separate optional experiment.
- Keep reference targets, entrapments and library search decoys distinct, with only `entries` eligible for either assay role. Preserve modified-sequence uniqueness, charge matching, seed reproducibility, existing file columns and the no-entrapment-spectra rule. Entrapment matching changes *which* library challenges are paired, so old outputs with and without replacement may change once this part is enabled; the Part 1 no-replacement equivalence promise applies to the isolated seed fix, not the combined algorithm.
- First compare matching to the current nearest-first assignment on small and representative inputs. Use a local, deterministic augmenting-path implementation if it is sufficient; consider general max flow only if the measured conflicts require it. Bound candidate expansion and search so a 99k-entry library does not create an all-pairs graph. No new dependency is planned.
- A preference for underfilled RT/m/z regions is an **optional experiment**, not a default selection rule or acceptance criterion. Compare its yield and selected-population distribution with capacity-only selection; do not claim it is more representative of a real PRM assay or improves detectability without evidence.

### Implementation details to settle after the pilot

- Reuse `rawDia.getRanges()` for the m/z-window list. For overlapping windows, compare all containing windows and select the best usable one; do not assume the first containing window is the right choice. The precise center tolerance or isotope margin is a decision item.
- Read observed peak start/stop from the library through the repository's pinned EncyclopeDIA API if it preserves these fields. Verify that `ChromatogramLibraryEntry.getRtRange()` exposes the values used in the `.elib`; otherwise propose the smallest Context-side read path. Scheduling can shift the RT center and widen the window, provided both accepted bounds are covered and the output format remains compatible.
- Preserve existing 2–7 argument CLI invocations. Decide any new capacity or centering options only after the pilot; update README and usage text for approved options.
- Tests should cover center and RT boundaries, overlapping-window selection, capacity at peak overlap, an augmenting-path reassignment, impossible trap ratios, seeded determinism, and a large-library performance bound. Entrapment scans remain absent from masked files.

## Acceptance criteria

- [ ] Each seed's initial and replacement targets come from one stream starting at `1 + seed`; no replacement round restarts at another seed's start.
- [ ] For the isolated seed fix, seeds without replacement rounds give identical outputs before and after the change; the later selection algorithm may intentionally change assay contents. Existing CLI invocations and file formats remain accepted.
- [ ] The new regression test fails on the old code and passes on the new; all `TargetedBootstrapperTest` tests pass on JDK 17.
- [ ] The full `-Ppackage verify` result on JDK 17 is recorded, with pre-existing failures named.
- [ ] README updated; affected older outputs explained.
- [ ] Pilot results presented; Ariana's decisions on centering, RT-bound use, capacity and matching limits recorded, with a revised approval checkpoint if material parameters differ from this plan.
- [ ] The pilot reports a justified capacity range, target concurrency, target yield and complete-entrapment assignment rate on the supplied data, with timing and failure cases; Ariana approves final parameters before implementation of Part 2.
- [ ] Revision 4: the masked `.dia` stores only the input file's name, not its directory path; the new test fails on old code and passes on new; the same seeds generated from two differently named folders give byte-identical masked `.dia` files; assay and assignment outputs are unchanged.
- [ ] Revision 5: the fixed-window pilot reports the usable-target pool and concurrency in targets and distinct windows for the two matched HeLa comparison points and the IL2A ion-trap pairing, with the sensitivity sweep and the cd8 baseline, and states that entrapment peptides are never targets and are not shared among targets; Ariana decides the usability rule at CTX019-015.
- [ ] Pilot results name the scoring policy behind every yield; the entrapment-separation comparison against observed bounds and retained-scan overlap is reported (Revision 3, amendments 1 and 2).
- [ ] Entries whose library RT falls outside observed peak bounds are excluded from both reference and entrapment selection; the excluded count and any consequent infeasibility are reported clearly.
- [ ] For any approved Part 2 implementation, no cycle exceeds the approved target cap; every scheduled target RT interval covers its accepted observed lower and upper peak bounds; every target has the requested number of distinct, eligible entrapments, including a case that needs reassignment; seeded runs are reproducible and impossible `numberOfPeptides` or trap requests fail clearly, without silently reducing them.
- [ ] Until Useful review findings, dispositions and residual risks recorded; Ariana's final review; Report written under `docs/reports/` in the repository.
- These checks do not establish improved sensitivity or general FDR validity. Small-fixture tests show only that the selection logic behaves as specified.

## Until Useful review

- Review the approved implementation diff against the frozen plan. The review covers:
  - the smallest practical change and reuse of existing code;
  - no dependency changes;
  - unchanged outputs where promised;
  - test strength (fails on the old code);
  - scientific behavior: populations, identities, determinism.
- Record findings, dispositions, checks and residual risks in `TASKS.md`.
- `APPROVE` from the review means ready for Ariana's final review, not accepted. `NEEDS_INPUT`, `FAILED` and `STOPPED` halt automatic continuation.

## Out of scope

- Library search-decoy generation or filtering inside the search engine. CTX-019's assay selection uses only the `.elib` `entries` population; `decoyentries` must stay excluded.
- A default centering threshold before the feasibility study and Ariana's decision. Handling of missing or reversed bounds in other libraries and any symmetric-window fallback require an explicit decision; the supplied library's 811 out-of-bound entries are excluded from both roles.
- Changing `RandomGenerator.randomInt` or the index mapping (`Math.abs(x) % size`), whose statistical quality has not been evaluated.
- Changes to EncyclopeDIA, msrawjava, or Context's scoring, Percolator, mProphet or FDR workflows.
- Git delivery planning; it starts only when Ariana asks.

## Open questions

1. Centering: whether, which rule and default (decided in 2b).
2. RT bounds: observed peak start/stop and exclusion of the 811 out-of-bound entries from both roles are decided by Ariana. After the pilot, decide padding, if any, and policy for missing or reversed bounds in other libraries.
3. Capacity: points-per-peak criterion, timing/overhead data, safety margin, default or required user parameter, and interval endpoint convention.
4. Matching: maximum candidate expansion and bounded backtracking policy; measure yield and resource use before freezing these details.
5. Verify the supplied `.dia` window layout against Ariana's 4 m/z staggered/deconvoluted and 1–2 m/z GPF description in 2a.
6. CTX-019 priority remains unset. Ariana reports CTX-016 is complete in another account/computer; reconcile backlog status separately, without changing CTX-019's technical approval scope.
7. Save the required Report under `docs/reports/` with the unique date-stamped filename specified in `AGENTS.md`. Ariana also provided a Google Drive `ctx-019` folder for a Report copy: https://drive.google.com/drive/folders/1mIQTNaHLO-9ph5fxVuF4OUeMtqFYo7ix?usp=sharing. Her permission covers the Report, not the input datasets or pilot outputs.

## Documentation handoff

- Ariana requested a final targeted-bootstrapper documentation pass. After implementation and before final validation/review, check README and CLI usage against actual inputs, defaults, file outputs, scheduling rules, seed behavior, exclusions and failure messages; fill gaps with concise examples. Do not reinterpret existing public syntax or formats without a separate approved change.
- Ariana says the existing random generator was externally validated. CTX-019 preserves it and does not repeat that validation; record this as Ariana's statement rather than a new validation claim.
