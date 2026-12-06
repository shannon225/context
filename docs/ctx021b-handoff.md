# CTX-021b implementation handoff

## Start here

- Work in `/Users/arianashannon/Documents/ChatGPT/context/ctx021b` on branch `ctx021b`, based on `origin/ariana/scoring` at `954576a`. `CTX-021` is the repository tracking ID. `CTX-021b` is the active implementation name.
- Ariana approved the revised plan and authorized implementation in this chat on December 6, 2026. Focused verification and all 27 production Context mProphet runs are complete. The Report and Ariana’s final review are pending.
- The separate checkout at `/Users/arianashannon/Documents/GitHub/context` is on `bootleak2` and contains unrelated local edits. Use it for reference only.

## Document map

| Source | Where to look |
| --- | --- |
| Google implementation record | [CTX-021b approved draft r2](https://docs.google.com/document/d/1pTdamJAyV90ghKSjbjdS_wFnd9OtlkBRSz9pRJTzmFM/edit). Sections 2–4 cover acceptance criteria and design. Section 5 records the Astral check. Sections 7–8 cover validation and example commands. The checklist pins the exact approved revision. |
| Feature checklist and work log | [docs/tasks/CTX-021.md](tasks/CTX-021.md). Use its stable `CTX021-*` task IDs, dependencies, and dated log. [TASKS.md](../TASKS.md) is the root index. |
| Repository workflow | [AGENTS.md](../AGENTS.md) and [README.md](../README.md) in `ctx021b`. Ariana’s newer working copy of `AGENTS.md`, which she asked this chat to reread, is at `/Users/arianashannon/Documents/GitHub/context/AGENTS.md`. Read it without editing `bootleak2`. |
| Until Useful canonical plan | [docs/uu-ctx021b.md](uu-ctx021b.md) is the local canonical plan for the approved implementation. |
| CTX-019 historical reference | In the `bootleak2` checkout, see `docs/uu-ctx-019-bootleak-2.md`, `docs/reports/2026-11-22-CTX-019-Report.md`, and commit `e0651a9`. CTX-021b’s approved draft governs the new implementation. |

## Implementation pointers

- Start with `TargetedBootstrapperCLI.main` and `TargetedBootstrapper` in `src/main/java/org/searlelab/context/io/`. Add the opt-in `--window-mode fixed` path, keep the positional baseline, and reuse the assay and assignment writers. Follow checklist tasks 003–007 for CLI, metadata, selection, and masking.
- Keep the seeded random generator and library row order. For each accepted target, resolve one stored MS2 isolation window with scans during its RT schedule. Use the same exact stored window for entrapment eligibility and masking. The CTX-019 M+1 and minimum edge-distance requirements were dropped.
- For an entrapment, compare both its scheduled interval and its measured peak interval against every relevant target’s buffered schedule. A target is relevant when its stored window contains the candidate’s precursor m/z. The buffer precedence is explicit `--rt-buffer` in seconds per side, then valid library `-expectedPeakWidth` in seconds per side, then 2.5% of gradient duration per side. Use the DIA’s recorded RT span across fractions as a proxy when only that span is available. Report the value and source. `--rt-buffer 30` adds 30 seconds to each end. The local `IL2_and_IL15_Combo.elib` has `-expectedPeakWidth=25`. Its paired `IL2A_GPFDIA_0combined.dia` has no expected-width metadata.
- Adapt `WindowAwareEntrapmentMatcher` for bounded reassignment. Keep closest-first candidate order and rebuild the eligible set after replacing a target. Distinguish a completed search with no full assignment for the current target set from a search stopped by its work limit.
- Mask from selected targets only. An `isDecoy = TRUE` row stays in the assay and assignment outputs and never initiates scan copying. Reopen the output to verify the exact scan union, stored bounds, timestamps, fractions, and `getRanges()` metadata.
- Keep at least one exact-window scan per target schedule for placement. A finished seed is ready for scoring when each selected window’s full-RT scorer-midpoint stripe has at least 10 MS2 scans and a finite, positive duty cycle. Report target counts and stripe counts separately. Flag ineligible stripes and their reasons. The scored stripe can differ from the exact-window scan union when stored windows overlap.
- `--max-concurrent-peptides` is an optional cap on simultaneously scheduled target peptides across fractions. Targets sharing a window count separately and entrapments use zero slots. Report peak active peptides and peak distinct active windows with or without a cap.
- For reusable CTX-019 code, inspect `FixedWindowGrid.read()`, `BootstrapLibraryMetadata`, `WindowAwareBootstrapSelection.Schedule`, `WindowAwareEntrapmentMatcher`, and `WindowAwareBootstrapRun.writeMask` at commit `e0651a9`. `WindowAwareBootstrapTest` contains reference test cases. Bring over only the pieces needed for CTX-021b.

## Validation and handoff back

- Use Java 17 and focused JUnit 4 tests. Verify the positional baseline, deterministic seeds, RT buffer precedence and boundary cases, concurrency accounting, and exact scan IDs, times, and fractions against a documented fixture.
- The Google record’s Astral check reports 39 scheduled exact-window MS2 scans and 307 eligible same-charge sequences for one target. Downstream validation must exercise the scorer itself. In Context’s [`EncyclopediaTwo.java`](../src/main/java/org/searlelab/context/encyclopedia/EncyclopediaTwo.java), see lines 439–440, 456–475, and 527–530. The two skip paths occur before the next stripe and its entries are loaded. Test a 9-scan stripe followed by a 10-scan stripe, and test a nonpositive duty cycle separately. Confirm the second stripe gets its own entries and scans. If the fixture reproduces stale entries or scans, Ariana has explicitly approved a targeted fix to Context’s stripe advancement. The production full-stripe minimum stays at 10.
- Run a separate 10-versus-6 threshold comparison on the same finished masks with identical assignments and scoring settings. Use a validation-only 6-scan setting. Check 5, 6, 9, and 10 in the fixture. Report which 6–9-scan stripes newly reach scoring, target and entrapment outcomes at matched confidence cutoffs, and whether affected targets have six scans in their own measured peaks. Count unique retained exact-window scans within closed measured peak bounds and mark coverage unavailable when the bounds are invalid or missing. Ariana will decide on any production threshold change after reviewing the comparison.
- Ariana picked Astral HeLa 2 m/z, IL2A GPF with the IL2/IL15 library, and Exploris CD8 2 m/z GPF for the Codex tests. The completed diagnostic used caps of 20 and 5. Compare positional baseline, uncapped fixed mode, and capped fixed mode with matched inputs, seeds, and downstream scoring settings. Keep any Codex-run test copies and generated outputs under `/Users/arianashannon/Documents/Codex`.
- Keep approvals, decisions, checks, and outcomes in the feature checklist and Google record. Follow the Until Useful review and report workflow, then hand the work back for Ariana’s final review.

## Checkpoint artifacts

- The [feature work log](tasks/CTX-021.md#work-log) records commands and outcomes. In `/Users/arianashannon/Documents/Codex/ctx021b-validation`, see `fixed-window-smoke`, `sparse-window-smoke`, and `sparse-paired`. The latter contains raw feature outputs from the same sparse mask at both thresholds. The raw-feature smoke probe did not estimate downstream confidence.
- For representative scoring, use the verified jar at `verify-source/target/context-0.0.2-SNAPSHOT.jar` under that validation folder. For the six-scan trial, place `six-scan-overlay/classes` before the jar on the Java classpath and run `org.searlelab.context.Context` with the same scoring arguments. Use separate output/cache directories and score the same masks in both runs. The overlay contains the scorer compiled with only the minimum changed to six. Use the original jar to generate all bootstrap masks.

- Representative test outputs are under `/Users/arianashannon/Documents/Codex/ctx021b-validation/representative-20261206-165049`. Read `bootstrap-summary.tsv` and `scoring-summary.tsv` alongside the checklist’s dated log. Confidence counts in these tables are from the separate legacy diagnostic on empirically scored features.
- Production mProphet outputs are under `/Users/arianashannon/Documents/Codex/ctx021b-validation/production-confidence-10scans-20261206-175119`. The `summary.tsv` table lists all 27 results, and `plots/final` contains the dataset figures and supporting tables. Ariana confirmed the 10-scan production minimum.
