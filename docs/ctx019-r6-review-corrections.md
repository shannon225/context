# CTX-019 revision 6: pilot corrections and documentation handoff

2026-11-22, America/Chicago. Supporting evidence for CTX019-030 through 032; this is not the final feature Report or acceptance of Part 2. Ariana authorized these corrections after the Codex review. Canonical scope: [plan r6](uu-ctx-019-bootleak-2.md). The existing seed-state and filename-metadata changes are preserved; no additional production Java or CLI behavior is introduced.

> Timing follow-up (CTX019-033, 2026-11-22): [acquisition-time and capacity clarifications](ctx019-capacity-timing-clarifications.md) distinguishes central observed injection maxima from configured settings and historical scan gaps. Slides now use the central-injection proxy references; the gap-only numbers and fixed K = 10 / K = 32 case settings below are preserved as historical r6 evidence.

## Results

- Production accurate modified-sequence identity now determines uniqueness in the pilot. Charge is retained on the selected precursor and excluded from the uniqueness key. Draws reject already selected sequences; they do not sample uniformly from a deduplicated sequence list. The latter would change precursor selection weights.
- All four original M+1/M+2 precursor pool counts are reproduced. IL2A's M+1 pool contains 49,300 precursor rows but 25,006 distinct modified sequences; the corresponding counts coincide for cd8 (80,518) and the two HeLa libraries (58,065 and 50,574). Pool percentages continue to use the full input library as denominator, with RT-invalid entries excluded from numerators.
- The scratch generator implements Java signed int32 arithmetic followed by signed remainder by 2,147,483,647. The pinned Java oracle verifies boundary states, including the three previously mishandled extrema, and the saved 4 x 2,000 draws. Nine baseline assay comparisons match production modified sequence, m/z, charge, RT and assay role. These checks do not prove statistical independence between seeds.
- The corrected concurrency sweep retains Python random draws (seed 20261122, 200 draws per cell), now enforcing sequence uniqueness. It remains separate from the production-generator selection comparison.
- Matching now distinguishes COMPLETE, NO_COMPLETE_MATCHING_FOR_TARGET_SET, and SEARCH_LIMIT_REACHED. The second outcome is restricted to the full eligible graph for the current fixed target set. Budget exhaustion stops the scenario and never triggers target replacement. Greedy target-draw and replacement-round limits report TARGET_SEARCH_LIMIT_REACHED; they are not evidence of library-wide infeasibility.

## Capacity models

The following medians use 500 unique-sequence targets, M+1 eligible precursors, and library RT +/-2 min. They are scheduling diagnostics, not instrument guarantees.

| Pairing | Concurrent targets | Pooled distinct windows | Maximum windows in one injection | Projected K at 8 points |
|---|---:|---:|---:|---:|
| cd8 | 47 | 44 | 14 | 32 |
| HeLa 2 m/z | 104 | 87 | 87 | 77 |
| HeLa 1 m/z GPF | 106 | 96 | 68 | 86 |
| IL2A | 52 | 47 | 19 | 60 |

Pooled windows describe a hypothetical combined fixed-window assay. Per-fraction windows describe separate GPF injections. Precursor-centered PRM counts precursor scan events; a deliberately shared fixed-window schedule counts distinct scan events. These are different acquisition models, not interchangeable display units. K is a projection from median observed peak width, the measured DIA MS2 gap and assumed overhead of two such gaps; it does not guarantee the chosen points criterion for narrower peaks or specify real PRM timings.

Following Ariana's clarification, the figures are separated: **Median peptides/cycle** labels the target-only figure, and **Median MS2 windows/cycle** labels the pooled-versus-separate-injection figure. Each curve is the median of its own maximum over RT across 200 draws; peaks need not occur at the same time. The purple per-injection curve does not represent the scan demand of the full combined assay.

## Actual available scans

For each RT-valid precursor, count stored spectra whose fraction and chosen best effective window match and whose scan time is within the closed observed start/stop bounds. Counts use saved scan timestamps; no interpolation, cadence rescaling or score threshold is applied. This is available sampling in the input, not a claim that a new masked Java output has been generated.

| Pairing, M+1 pool | Median recorded scans | Precursors with at least 8 scans |
|---|---:|---:|
| cd8 | 6 | 19.0% |
| HeLa 2 m/z | 3 | 23.2% |
| HeLa 1 m/z GPF | 3 | 27.2% |
| IL2A | 11 | 78.6% |

Masking fewer targets cannot add measurements that were not recorded. The earlier width/cadence approximation of about two HeLa sampling intervals is replaced by the direct median of three stored scans. None of the RT-valid, in-window precursors has zero scans within its observed bounds in these exports.

## Combined production-generator comparison

252 cd8 scenarios, two workers, 44.64 seconds wall time. Seeds 1-3; 101 targets; RT half-windows 0.5, 2, 5 minutes; 1, 3, 5 entrapments; nine variants cover legacy selection, observed-bound exclusion/coverage, M+1 and caps 10/32 with nearest-first or reassignment. Nine additional scenarios use 500 targets, +/-2 min, three entrapments and K=32 in the three capacity models. These settings are sensitivity values, not approved production defaults.

232 scenarios completed and 20 reached explicit target-search limits (19 draw limits, one replacement-round limit). No matching budget was exhausted in the real-data comparison. Limits: 25,000 target draws, 100 assignment rounds, 200,000 examined matching edges per attempt. Matching limits are recorded per attempt; target draw count spans the entire scenario. Synthetic tests exercise actual matching-budget exhaustion separately.

| Setting | Completed / attempted | Interpretation |
|---|---:|---|
| 101 targets: legacy, observed bounds, M+1, and each K=32 variant | 27/27 for each variant | Feasible for these seeds/settings |
| 101 targets, K=10, nearest-first | 18/27 | All nine +/-5 min cases hit target-draw limit |
| 101 targets, K=10, reassignment | 18/27 | Same completion count; no demonstrated yield gain |
| 500 targets, K=32, target events | 2/3 | One target-draw limit |
| 500 targets, K=32, pooled windows | 2/3 | One assignment-round limit |
| 500 targets, K=32, windows per injection | 3/3 | Does not establish single-injection pooled feasibility |

All successful results pass checks for exact target/trap totals (78,675 validated entrapment assignments in total), unique modified sequences across both roles, same charge, <=1000 ppm, every applicable RT/m/z exclusion, required RT-bound coverage, and the selected cap unit. Exact stored-scan checks find zero entrapments whose observed bounds overlap retained scan timestamps in either the chosen-best-window model or the legacy all-containing-window model. The latter retains windows whose centers satisfy the existing 1.0 m/z half-window condition. No per-fraction RT realignment is introduced.

Reassignment succeeds in synthetic cases where nearest-first fails, but did not improve completion in the tested 101-target cases. Do not present an empirical sensitivity/runtime benefit without further evidence. One representative worker used 281 MiB peak RSS (macOS resource.getrusage); this includes input loading and one 101-target combined scenario, not aggregate memory for the entire two-worker sweep. A /usr/bin/time -l attempt could not read kern.clockrate in the sandbox; the Python resource measurement is used instead.

The earlier 67/73/34 numbers count rejected targets, not rounds. For the baseline +/-5 min, three-entrapment cases, replacement rounds are 6/7/4 (7/8/5 assignment passes including the initial one).

## Effective coverage and signal-level limits

M+1/M+2 inclusion tests measure the stored effective window geometry, not quadrupole transmission. cd8's 2 m/z bins are demultiplexed from wider physical acquisition windows. Computationally demultiplexed sub-windows cannot be used alone to infer physical isotope loss or a measured transmission profile; see [Amodei et al., overlapping-window DIA](https://pmc.ncbi.nlm.nih.gov/articles/PMC6445824/), especially the distinction between computational selectivity and ions physically collected across the original window.

M+1 remains a candidate sensitivity setting; M+2 and edge distance remain diagnostics. Selecting a hard default requires signal/chromatogram and scoring evidence and Ariana's CTX019-015 decision. No new CTX-020 scoring, FDR calibration, identification performance, or real PRM instrument timing was measured in this correction.

## Reproducibility and validation

Evidence resides in ignored `tmp/ctx019/corrections-r6/`: `identities/` (pinned Java reader exports and RNG oracle), `results/pool/`, `results/concurrency/`, `results/sampling/`, `results/comparison/`, and `results/figures/`. `manifest.json` records source/output SHA-256 digests. `original/` preserves pre-correction files; historical pilot outputs stay untouched. Original inputs are opened read-only or copied by the pinned library reader into the scratch temp directory, then closed.

Scripts are the corrected existing `pilot-hela/scripts/pool.py`, `fixedwin_concurrency_v2.py`, and `pilot-cd8/scripts/07_sim.py`, `08_validate.py`, plus narrowly scoped helpers `unique_draws.py`, `recorded_sampling.py`, `14_review_comparison.py`, `15_review_figures.R` and `corrections-r6/LibraryOracle.java`.

Example commands from repository root (use absolute paths or set CTX019_RUN_ROOT to the repository's absolute tmp/ctx019 path):

```sh
python3 tmp/ctx019/corrections-r6/test_corrections.py
python3 tmp/ctx019/pilot-cd8/scripts/08_validate.py tmp/ctx019/pilot-cd8/run-20261121-A
(cd tmp/ctx019/pilot-hela && python3 scripts/pool.py --identities ../corrections-r6/identities --output ../corrections-r6/results/pool)
```

`pool.py` additionally needs its working directory to contain the original `grid/`; run it from `tmp/ctx019/pilot-hela` and pass absolute identities/output paths. Concurrency and recorded-sampling scripts accept `--pool`, `--grid`, and `--output`; comparison accepts `--baseline`, `--pool`, `--sampling`, `--grid`, `--output`, and `--workers`. Full exact commands are in the correction README.

The native guide and 33-slide deck are synchronized. Structural issue checks report zero issues; the full deck and split figures were rendered and visually checked. Peptide concurrency is slide 25 and window counts are slide 33.

Eight focused tests pass, including 1,024 small graph/trap-demand combinations checked against exhaustive enumeration, successful augmenting reassignment, budget boundary/unknown semantics, no replacement on budget exhaustion, modified-sequence uniqueness across charges, closed scan endpoints and cap-unit differences. The corrected baseline oracle matches all nine saved production assays. The review's isolated Java 17 bootstrapper tests passed 16/16; no new production Java changed in this correction. Full Maven package verification and final Until Useful feature review remain CTX019-019/020 work.

## Document-by-document handoff

| Artifact | Update |
|---|---|
| Google implementation guide | Synchronize current status, completed seed regression/README/baseline-pilot steps, r4 filename change, r5 fixed-window study and r6 corrections. Record explicit matching outcomes, corrected scan measurements and combined comparison. Preserve old approvals/logs. Keep numerical defaults and Java implementation pending CTX019-015. |
| Canonical plan | Adopt approved r6 amendment at this correction handoff; freeze it during the loop. Keep prior revisions and their provenance. |
| TASKS.md | Correct the current header, append tasks 030-032 and dated validation/disposition log. Preserve historical 014/028 completion records and task IDs; do not mark final acceptance on Ariana's behalf. |
| Pilot READMEs and draft evidence report | Add a prominent r6 pointer, exact commands, new counts, actual sampling, capacity-model definitions, explicit search limits and boundaries of the evidence. Preserve original outputs and pre-correction text in the correction snapshot. |
| Slide 2 | Current status: 16 tests, corrected combined pilot complete; parameter decisions remain. |
| Slides 3 and 14 | Relabel 67/73/34 and the sweep table as rejected-target counts. Use search-failure wording rather than a proof of library-wide impossibility. |
| Slides 7, 16, 17 | Distinguish effective coverage from physical transmission and measured scans from width/cadence approximations. |
| Slide 25 | Use a target-only figure labeled Median peptides/cycle. Explain that x is the full assay size, y is median peak scheduled peptides, and dashed K assumes one scan per target. |
| Slides 21 and 23 | Fill the existing empty four-rung figure slots from the unchanged geometry counts and fix text fit. |
| Slides 28-30 | Update evidence scope, remove unsupported hard-default implications, state remaining signal-level/default decisions and completed feasibility work. |
| New slides 31-32 | Add direct recorded-scan measurements and combined-selection results with three matching outcomes. |
| New slide 33 | Separate window counts from peptides. Orange shows combined pooled windows; purple shows the busiest separate injection. Label Median MS2 windows/cycle and explain that the curves can peak at different times. |
| Product README/CLI | Keep production descriptions intact while Part 2 remains unimplemented. CTX019-023 will document final options, default/unit/eligibility behavior and errors after CTX019-015. |

No new default is implied. Ariana still chooses the assay/capacity model, K/points/overhead policy, M+1 or edge criterion, RT scheduling/padding and invalid-bound policy, matching/selection limits and fallback behavior, and whether the new mode becomes default. Physical transmission, identification benefit and production Java runtime remain unvalidated.
