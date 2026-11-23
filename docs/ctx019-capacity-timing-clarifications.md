# CTX-019: acquisition timing and presentation clarifications

2026-11-22. Supporting record for CTX019-033, authorized by Ariana in chat. Supplements [revision 6 evidence](ctx019-r6-review-corrections.md); the approved r6 plan and historical comparison are preserved. No production code, CLI defaults, original `.dia` files, or previously executed case settings change.

Presentation follow-up: [the full 35-slide clarity review](ctx019-slide-clarity-review.md) records terminology, denominator and acquisition-time clarifications. Underlying timing evidence and sensitivity settings below are unchanged.

## Capacity and demand

Use `K = N` for numeric values. K is a capacity limit in MS2 scan slots per cycle, rather than a universal instrument coefficient. A simple projection is `K = max(0, floor((w/P - O)/tau))`, where w is a chosen chromatographic peak width, P the required points across that width, O other time per cycle, and tau effective MS2 event time. Narrower peaks, more required points, longer limiting fill/readout time or more overhead reduce capacity.

Resolution/transient length, detector, actual ion filling/AGC behavior, ion flux, fill/readout overlap, scan range, microscans, MS1 cadence, transfer and scan switching can affect timing. Proteome and chromatography affect measured peak widths and ion flux. Assay size, density and scheduled RT intervals determine scan demand, which must be compared with K in matching units. Shared fixed-window assays count windows; precursor-centered PRM counts precursor events. Their capacities cannot be compared with peptide demand as though the units were interchangeable.

The original pilot's T_MS2 is the median within-fraction MS2 start-to-start gap, summarized by a median across fractions. It is neither an average ion injection time nor a configured maximum. A start-to-start gap includes effects of the recorded scan schedule; it is only a baseline timing proxy here.

## Selected acquisition-time interval and measured injection

Ariana's final choice supersedes the earlier 75% and 60% suggestions: use the **middle 50% of each file's recorded acquisition span**, labeled an **acquisition-time interval**, not a solvent-gradient interval. Implementation uses the minimum and maximum stored MS2 ScanStartTime across the file, then `[start + 0.25*span, start + 0.75*span]`, inclusive, consistently across fractions. For 110/75/35-minute spans starting at zero this would be 27.5–82.5 / 18.75–56.25 / 8.75–26.25 minutes; actual intervals below follow the timestamps. Only positive finite IonInjectionTime values are summarized. Stored seconds are converted to milliseconds.

| File/pairing | Selected acquisition-time interval (min) | Middle-50% maximum observed injection (ms) | Whole-file maximum (ms) | Configured method field (ms) |
|---|---:|---:|---:|---|
| cd8 | 27.505–82.505 | 119.000 | 119.000 | Unavailable |
| HeLa 2 m/z | 9.449–28.344 | 3.548 | 3.548 | DIAScan `Time (ms) = 3` |
| HeLa 1 m/z GPF | 9.449–28.345 | 3.524 | 3.632 | Unavailable |
| IL2A | 18.770–56.308 | 100.000 | 100.000 | Unavailable |

A method's allowed injection time and a recorded scan's injection time are separate fields. Only HeLa 2 m/z exposes the relevant DIAScan Time field in saved method metadata; the 3 ms setting and 3.548 ms observed value are both retained without attributing their difference to an unverified cause. Missing configured settings remain unknown. The central maximum describes the measured region, not a guaranteed future upper bound; whole-file maxima remain available for comparison. Under AGC, filling can finish before the allowed maximum.

## New sensitivity plot and updated references

Slide 34 adds a four-panel plot using the measured width/timing for each pairing. Teal requires 8 points per peak and orange 12. The horizontal axis is assumed maximum ion accumulation **actually used** per MS2, from 1–250 ms. The dotted line is the measured central maximum; the teal point evaluates the 8-point projection there.

For this illustrative complete-overlap model, `tau(I) = max(g, I)`, with baseline median scan-start gap g and assumed fill I; `O = 2g` remains the earlier overhead assumption. This is not a calibrated readout/transient measurement or worst-case instrument model. Fixed overhead and full fill/readout overlap are assumptions; additional transfer/switching time or weaker overlap could reduce K. Curves assume every MS2 uses the displayed fill allowance; a configured maximum alone does not establish actual throughput.

| Pairing | Median width (s) | Baseline gap (ms) | Central event proxy (ms) | Prior gap-only K, 8 points | New proxy K, 8 points | New proxy K, 12 points |
|---|---:|---:|---:|---:|---:|---:|
| cd8 | 19.274 | 69.092 | 119.000 | 32 | 19 | 12 |
| HeLa 2 m/z | 3.167 | 5.005 | 5.005 | 77 | 77 | 50 |
| HeLa 1 m/z GPF | 3.542 | 5.005 | 5.005 | 86 | 86 | 56 |
| IL2A | 16.705 | 33.447 | 100.000 | 60 | 20 | 13 |

The unchanged 200-draw demand curves on slides 25 and 33 now use dashed references K = 19 / 77 / 86 / 20 under this proxy. Each demand value is the median of per-draw maximum concurrency; the different curves' maxima need not occur at the same time. Target-only y-axis: Median peptides/cycle. Window-model y-axis: Median MS2 windows/cycle. Slides 11 and 13 explain the earlier scan-start timing assumptions in presenter notes, with plain-language audience-facing titles. Slide 12 is preserved in full; its historical sensitivity assumptions still apply to that example. These projections do not select a production default, promise sensitivity or establish sampling for every peak width.

## Exactly what the 252 executed cases contain

These are already executed sensitivity cases, rather than 252 planned future experiments. The original grid is 9 variants × 3 RT half-windows (0.5, 2, 5 min) × 3 entrapment counts (1, 3, 5) × 3 seeds (1–3) = **243**, all at 101 targets. The extension is 3 variants (G/H/I) × 3 seeds = **9**, at 500 targets, ±2 min, 3 entrapments and K = 32. Total: **252**.

| Variant | 101-target attempts | 500-target attempts | Total |
|---|---:|---:|---:|
| A Legacy selection | 27 | 0 | 27 |
| B Observed RT bounds | 27 | 0 | 27 |
| C B + M+1 coverage | 27 | 0 | 27 |
| D C + K = 10; nearest-first | 27 | 0 | 27 |
| E C + K = 10; reassignment | 27 | 0 | 27 |
| F C + K = 32; nearest-first | 27 | 0 | 27 |
| G C + K = 32; reassignment | 27 | 3 | 30 |
| H G; K counts pooled windows | 27 | 3 | 30 |
| I G; K counts windows per injection | 27 | 3 | 30 |
| Total | 243 | 9 | 252 |

Zero means that extension was not run for that variant. Existing caps K = 10 and K = 32 remain the original sensitivity settings; they are not retroactively changed to the new timing references. 232 completed and 20 reached target-search limits (19 draw limits, one round limit), without demonstrating library-wide infeasibility. No matching budget was exhausted in this real-data grid. Slide 32 explains the arithmetic; new native-table slide 35 gives the variant counts.

## Recorded sampling and native slide formatting

Slide 31 now says “Choosing K cannot change scans already recorded.” Original `.dia` windows, timestamps and spectra stay unchanged. Masking writes a separate subset of existing scans; reducing selected targets cannot synthesize scans, shorten recorded revisit time or improve retrospective points per peak. Future real PRM settings can change a new acquisition, which is a separate experiment. Stored scan counts are available sampling, not identifications.

Body lists were consolidated into one native Google Slides bullet box per logical section, with native paragraph bullets rather than separated item text boxes. Titles, metric cards, captions, figures and tables retain their roles. Numeric K labels use `K = N`. Slide 12 received no mutation request; its native text, styles, geometry, notes and image source identity match the before snapshot. Its exported signed image contentUrl changes on read and is excluded from semantic comparison.

## Evidence and verification

Ignored evidence root: `tmp/ctx019/capacity-clarifications-20261122/`. Reproduction, from that directory on this machine:

```sh
python3 timing_stats.py
python3 plot_inputs.py
/usr/local/bin/Rscript capacity_plots.R "$PWD"
python3 check_timing.py
```

Scripts use the existing ignored r6 concurrency/comparison inputs and local read-only DIA paths. `results/injection_statistics.json` includes per-fraction counts and full/central injection summaries. `timing_inputs.tsv`, `injection_capacity_curve.tsv` and `case_breakdown.json` preserve machine-readable values. `figures/` holds the three generated charts. Native deck before/final snapshots, output checker, validation log and rendered QA are retained alongside a file-hash manifest. The scripts are exploratory evidence, not the production generator or CLI.

Validation checks the 25–75% endpoints, finite positive injections and fraction counts, central/whole maximum ordering, K calculations, eight monotone curves, point-count ordering, and 252 = 243 + 9 with 232 complete. Native readback verifies shared bullet boxes, table values, 35 slides and slide 12 semantic preservation. All 35 slides were rendered for QA, with focused inspection of edited layouts and a repair pass for title/caption spacing. A first table-edit request attempted deleting text from new empty cells and failed atomically; removing those redundant deletes resolved it without partial changes. No production test rerun is warranted for this documentation/timing-only follow-up; earlier Java checks remain historical evidence, and full feature verification, final Until Useful review and Ariana's acceptance remain open under the existing plan. CTX019-015 remains the numerical/default decision checkpoint.

Primary timing references: [Thermo Orbitrap Exploris software manual](https://docs.thermofisher.com/r/Orbitrap-Exploris-480-Software-Manual/2080878731v2en-US) describes AGC/max fill, transient overlap and points-across-peak settings; [UW Proteomics Resource PRM guidance](https://www.proteomicsresource.washington.edu/resources/knowledgebase/PRM/) describes instrument-dependent parallel fill/readout. The formula and curve values above are our explicitly stated exploratory model, not claims of throughput from either reference.
