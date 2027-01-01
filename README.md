# Context

Confidence estimation for targeted proteomics, built on EncyclopeDIA.

A set of targeted reference peptides is normally far too small to train a discriminant on. But the
same acquisition also contains a large background of non-targeted peptides that is big enough.
Context trains the discriminant on that background and applies it to the reference peptides.

Two engines can realize this:

* `percolator`: trains Percolator on the background peptides, applies the model to the reference
  peptides. q-values and PEPs from [pyIsoPEP](https://github.com/statisticalbiotechnology/smooth_q_to_pep)
  `q2pep --calc-q-from-fdr`, as in Context-MS. Background training uses Context-MS's Percolator arguments
  (`--post-processing-tdc --override --protein-report-duplicates`, Percolator's own defaults otherwise);
  EncyclopeDIA's Percolator training options are not applied and trigger a warning if set.
  *Changed in CTX-018:* earlier versions used `d2pep`, `-y`, `--maxiter 3` and EncyclopeDIA's `-N`/FDR settings,
  so `posterior_error_prob` values and Percolator weights from older Context Percolator runs are not comparable.
* `mprophet`: trains an mProphet LDA on the background peptides, applies it to the reference
  peptides. q-values from Benjamini-Hochberg, PEPs from Storey's method.

## 1. Get Context

### The container image, which needs nothing else installed

```bash
apptainer pull context.sif docker://ghcr.io/shannon225/context:latest
apptainer run context.sif --help
```

or with Docker:

```bash
docker run --rm ghcr.io/shannon225/context:latest --help
```

The image carries the Java runtime, Percolator and pyIsoPEP. This is the recommended way to run Context.

### Or the jar, if Java 17+ is available

Download `context.jar` from the [latest release](https://github.com/shannon225/context/releases/latest):

```bash
java -jar context.jar --help
```

Use Java 17 with the architecture listed below. The Context prediction libraries are
bundled; Context preserves each platform's native metadata in the executable jar.

| Platform | Execution and prerequisites |
|----------|----------------------------|
| Windows x86_64 | x64 Java 17; the Microsoft Visual C++ runtime required by PyTorch. See [DJL's Windows setup guidance](https://docs.djl.ai/master/engines/pytorch/pytorch-engine/index.html#windows). |
| Linux x86_64 | x64 Java 17 on a compatible glibc distribution, or the Linux container. |
| macOS Apple Silicon | ARM64 Java 17 for prediction. The bundled Percolator executable is Intel-only and also requires [Rosetta](https://support.apple.com/en-euro/102527) on macOS versions that support it. |
| macOS Intel | Use the `linux/amd64` container. The pinned predictor cannot run in an Intel macOS JVM. |

Windows ARM and Linux ARM do not have bundled native prediction libraries. These
architecture requirements apply to raw Context prediction; direct mProphet feature
input does not load the predictor. Platform CI exercises the packaged artifact on
Windows x86_64, Linux x86_64, and macOS ARM; a configured CI job is not evidence of a
passing run until its results are available.

On an Intel Mac, install Docker with Linux-container support, then run:

```bash
docker run --rm --platform linux/amd64 \
  -v "$PWD:/data" -w /data ghcr.io/shannon225/context:latest --help
```

Replace `--help` with the Context command and use `/data/...` paths for mounted inputs.
Use an image built from the revision you intend to validate; `latest` is a published
image and does not include uncommitted changes. To validate a local checkout, build
`docker build --platform linux/amd64 -t context-local .` and use `context-local` above.

The `mprophet` engine needs nothing else. The `percolator` engine also needs pyIsoPEP to derive
q-values and PEPs. We recommend to create an environment for it.

#### A Python virtual environment

Nothing is required beyond the `python3` (3.9+):

```bash
python3 -m venv ~/context-env
~/context-env/bin/pip install --no-cache-dir pyIsoPEP
```

Any suitable directory can be used. `~/context-env` is just a suggestion.

Then, tell Context where it is:

```bash
java -jar context.jar percolator ... -pyisopep ~/context-env/bin/pyisopep
```

On Windows, use PowerShell and the virtual environment's `Scripts` directory:

```powershell
py -3 -m venv "$HOME\context-env"
& "$HOME\context-env\Scripts\python.exe" -m pip install --no-cache-dir pyIsoPEP
& "$HOME\context-env\Scripts\pyisopep.exe" --help
```

Pass `-pyisopep "$HOME\context-env\Scripts\pyisopep.exe"` to the Percolator command.
Quote paths containing spaces. The jar already includes the native Percolator executable.

#### Or a conda / mamba environment

```bash
conda create -n context python=3.12    # or: mamba create -n context python=3.12
conda activate context
pip install --no-cache-dir pyIsoPEP
```

While the environment is active, Context can find it without `-pyisopep`:

```bash
java -jar context.jar percolator ...
```

#### Removing the environment

```bash
rm -rf ~/context-env
```
Or

```bash
conda deactivate
conda env remove -n context
conda clean --all        # optional: also drops conda's own cache of downloaded packages
```

## 2. Input files

Four files:

| flag | input | notes |
|------|-------|-------|
| `-i` | the acquisition | `.dia`, `.mzML`, or `.d` (Bruker). Thermo `.raw` must be converted first, [see below](#thermo-raw-files) |
| `-l` | the spectral library | `.elib` preferred, `.dlib` accepted |
| `-f` | the FASTA | the protein database the library was built against |
| `-massList` | assay / mass list | `.txt` (tab-separated) or `.csv`, at least 7 columns |

### The mass list

This is the list of the reference peptides. It is what tells Context which part of the run is the
reference peptides and which part is background. The format is a Skyline-style isolation list:

```text
Compound         Formula  Adduct       m/z       z  RT Time (min)  Window (min)  isDecoy
IGQVHHALDTTIK             (no adduct)  478.2684  3  16.226         0.5           false
IITTDLAHHVQGK             (no adduct)  478.2684  3  16.226         0.5           true
```

Context reads the peptide sequence, `m/z`, `z`, the RT centre and RT window width (both in minutes),
and `isDecoy`. `Formula` and `Adduct` are ignored and may be empty. Everything Context finds in the
acquisition that is **not** on this list becomes the background it trains on.

### Decoys

The assay `isDecoy` column labels entrapment peptides for validation. These are distinct from
matched search decoys used in target–decoy competition and confidence estimation. A plain Skyline
export stops at `Window (min)` and therefore has no entrapment labels. If the mass list is target-only, let Context build entrapment decoys: one decoy peptide
per target, same charge, same RT window, matched mass. Just add the flag `-generateDecoys`:

```bash
java -jar context.jar percolator -i run01.dia -l library.elib -f database.fasta \
  -massList run01_assay.txt -generateDecoys -o results_run01
```

It writes the expanded list to `results_run01/run01.assay.with_decoys.txt` and uses that. A list that
*already* has decoys is used unchanged, so the flag is harmless to leave on.

Raw Context scoring also retains its existing automatic expansion of target-only 7- and 8-column
assays. Under CTX-020, every resulting peptide—including generated entrapments—must occur in the
source library or supplied FASTA. Unsupported generated entrapments cause an explicit error. Supply
an assay containing supported entrapments to avoid automatic expansion; their `isDecoy` labels are
preserved. This requirement is separate from normal matched search-decoy generation.

## 3. Run Context

With the image:

```bash
apptainer run --bind "$PWD:/data" --pwd /data context.sif percolator \
  -i        run01.dia \
  -l        library.elib \
  -f        database.fasta \
  -massList run01_assay.txt \
  -generateDecoys \
  -o        results_run01
```

With the jar, the same run is:

```bash
java -jar context.jar percolator \
  -i run01.dia -l library.elib -f database.fasta \
  -massList run01_assay.txt -generateDecoys -o results_run01
```

Swap `percolator` for `mprophet` to run the other engine.

### Output layout

```text
results_run01/percolator/
  run01.peptide.reference.txt    reference target peptides, with q-value and posterior_error_prob
  run01.psm.reference.txt        the same at PSM level
  run01.rescored_features.txt    every reference feature, target and decoy, with its score
  model/                         the model learned on the background
  work/                          intermediate tables and files from pyIsoPEP

results_run01/context-mprophet/
  run01.peptide.reference.txt            reference target peptides, best row per peptide, with q-value and
                                         posterior_error_prob recomputed at peptide level (Context-MS's method)
  run01.psm.reference.txt                the same at PSM level
  run01.rescored_features.txt            every reference feature, target and decoy, with its score
  model/run01.weights.txt                the background model as feature/weight rows plus __bias__
  run01.peptide.reference.target.txt     target reference peptides (EncyclopeDIA q-values and PEPs, unchanged)
  run01.peptide.reference.decoy.txt      decoy reference peptides
  run01.peptide.background.target.txt    target background peptides
  run01.peptide.background.decoy.txt     decoy background peptides
```

Context mProphet prepares its input as Context-MS does: background and reference headers must match, features
constant on the background are dropped from both, and the training features are every column except id, label,
peptide, proteins, `ScanNr` and EncyclopeDIA's metadata columns (so `ExpMass` is a feature). Models are ranked by
passing count with ties kept in iteration order, and training folds are not capped in size. The standard and
targeted mProphet workflows are unchanged.

The first four `context-mprophet` files follow Context-MS's format and method: a Gaussian decoy null gives
p-values, Benjamini–Hochberg gives q-values, and Storey's local FDR (pi0 floored at 0.05, Silverman KDE on
logit p) gives PEPs, computed once over all reference rows and again over the best row per peptide. The
`*.target.txt`/`*.decoy.txt` files keep their earlier EncyclopeDIA values, carried over from the PSM level.

### Re-running without re-scoring

Scoring the acquisition leaves `run01_background.features.txt` and `run01_reference.features.txt` next to the acquisition, and both engines can start from those directly:

```bash
java -jar context.jar mprophet \
  -background run01_background.features.txt \
  -reference  run01_reference.features.txt \
  -f          database.fasta \
  -o          results_run01 \
  -prefix     run01
```

## Options

| flag | default | description |
|------|---------|-------------|
| `-i`, `-l`, `-f`, `-massList` | *required* | the four inputs above |
| `-background`, `-reference` | — | use these plus `-f` instead, to start from feature files already split |
| `-generateDecoys` | off | add entrapment decoys when the mass list has none |
| `-o` | next to the input | output directory |
| `-prefix` | the acquisition's name | base name for the output files |
| `-fdr` | `0.01` | peptide FDR threshold used for reporting |
| `-seed` | `1` | training seed for the background model (`percolator` and `mprophet`; not with `-standardPercolator`). The same seed and inputs give the same results as `AllWorkflowExecutorCLI --seeds` for that seed |
| `-pyisopep` | look on `PATH` | path to the `pyisopep` executable (`percolator` only) |
| `--pepMethod` | `q2pep` | pyIsoPEP method for Context Percolator q-values and PEPs: `q2pep` (as in Context-MS) or `d2pep` (`percolator` and `AllWorkflowExecutorCLI`; not with `-standardPercolator`) |
| `--foldFile` | — | `mprophet` only, diagnostic: train on the training/testing folds Context-MS exported (`docs/validation/ctx018_compare.py run-context-ms --export-folds`) instead of a random split, to compare the two tools without fold randomness |
| `--allow-legacy-features` | `false` | accept older direct split files without pair sidecars (`percolator` and `mprophet`) |
| `--prediction-store` | `prediction-cache` beside the acquisition | folder for stored predictions and shared working libraries (`features`, `features-folder`, and raw `percolator` and `mprophet` runs) |
| `--clear-stale-store-lock` | `false` | clear a prediction store lock left by an interrupted run (same commands) |

The `mprophet` command accepts only the flags shown in its `-h` output; `-generateDecoys`
is accepted on raw runs because Context scoring supplies assay decoys when needed.

## Thermo .raw files

Context reads `.dia`, `.mzML` and Bruker `.d`, but not Thermo `.raw`: the published jar and image
leave out Thermo's RawFileReader, whose licence forbids redistributing it. Convert first, with
ProteoWizard:

```bash
apptainer pull pwiz.sif docker://proteowizard/pwiz-skyline-i-agree-to-the-vendor-licenses
apptainer exec -B "$(mktemp -d /dev/shm/wineXXXX)":/mywineprefix \
  pwiz.sif wine msconvert run01.raw -o .
```

Then run Context on `run01.mzML`.

## Context matched-decoy feature scoring

`features-folder` scores paired `.dia` and assay-schedule `.txt` files. It builds a predicted
working library from the source `.elib` (shared by every run of that library; see below), chooses EncyclopeDIA 6.12.15's predicted or shuffled
decoy mode, and writes only the best scored peak group per search candidate set to the feature
TSV. A target with no predicted spectrum is excluded; a target with no predicted decoy is
reported as target-only and can be searched alone when predicted mode is selected. The
prediction report records both cases and the selected search mode appears in the pair sidecar.

```bash
java -jar context.jar features-folder \
  --library library.elib --fasta database.fasta --dia-folder input_runs \
  --start-seed 1 --end-seed 10
```

### Single-assay mode and known limitations

`--assay <assay.csv|.txt>` scores every `.dia` in `--dia-folder` against one assay, with no `_maskedN`
naming (it cannot be combined with `--start-seed`, `--end-seed` or `--input-prefix`); `--output-dir`
writes the feature files to a separate folder. An assay without decoys gets shuffled entrapment decoys
added, and by default every assay row, decoys included, must be in the source library or the FASTA.
`--allow-shuffled-entrapments true` searches such an assay anyway: decoy-flagged rows that are in neither
are not tracked as assay targets and are left out of `*_assay.detections.tsv`.

Known limitations:

- `ContextFeatureScorerSharedLibraryLiveTest` is `@Ignore`d. Its fixture assay
  (`IL2A_GPFDIA_0combined_masked0_assay.txt`) has a shuffled decoy row (`IITTDLAHHVQGK`, charge 3) that is
  in neither the library nor the FASTA, so the strict-source rule rejects it. The test failed the same way
  before the single-assay changes. Fix the fixture, or run the test with the opt-in, to re-enable it.
- The `--allow-shuffled-entrapments` option is recorded in the feature-cache identity only when it is on.
  Its identity token is still `synthetic-entrapments`, which keeps caches written before the rename valid.

The defaults Ariana selected are `--prediction-nce 27`, `--prediction-default-charge 2`, and
`--adjust-nce-for-dia true`. The charge setting is the NCE reference charge; each prediction
request still uses the source precursor's actual charge. Use `--candidate-diagnostics true` to
write a separate ranked pre-trim candidate TSV. It does not send losing candidates to the
feature TSV or confidence engines.

Predictions are stored and reused. By default Context keeps them in a `prediction-cache` folder
beside the acquisition; `--prediction-store <folder>` points several folders at one store.

- `prediction-cache/scribetwo-jchronologer-nce<NCE>-z<charge>-<dia|dda>.dlib` holds one predicted
  spectrum per modified sequence and charge, for targets and decoys. Its `ContextPredictionProfile`
  metadata value records NCE, default charge, DIA adjustment, and the Context, Encyclopedia, and
  JChronologer versions. A store written under a different profile is refused. Existing Context
  stores with a matching `.context-profile` sidecar are migrated to embedded metadata when opened;
  the old sidecar is preserved, and new stores create none. Only precursors not already stored are
  predicted, so a library that overlaps an earlier one predicts only its new peptides. Expect
  roughly 0.7 GB per million stored spectra.
- `prediction-cache/working-libraries/<library>_<identity>.elib` and its `_predictions.tsv`
  report are built once per source library, FASTA, search parameters, and prediction settings,
  and every run that uses them reuses them. They are kept after the runs. Concurrent runs wait
  for one build. If a build is interrupted, the next run moves the partial files to a
  `.failed-*` folder beside them and rebuilds.
- A store write lock left by an interrupted run stops later runs with the lock's host, process
  ID, and age. If no other Context run is using the store, rerun with
  `--clear-stale-store-lock true`. Context never clears a lock on its own.
- A spectrum read from the store can differ slightly from a fresh prediction of the same precursor,
  because JChronologer's output depends on how requests are batched. Measured differences were at
  most 1.7e-5 in relative intensity, 6e-5 in ion mobility, and 2.4e-4 s in retention time (one
  single-precision rounding step); fragment and precursor m/z were identical. Assignments and decoy
  choices are unaffected.

For a run named `run`, Context writes the raw `run.features.txt` with
`run.features.txt.pairs.tsv` and `run.features.txt.context.sha256`, and
`run_reference.features.txt` / `run_background.features.txt` with matching `.pairs.tsv` files.
The feature manifest records the run's inputs and the SHA-256 of the shared working library it
was searched against.
The pair sidecar is keyed by the existing feature `id`; it records target and decoy modified
sequence/charge keys, relation, prediction or shuffle method, eligibility, mode, and winner
status. Empirical assay entrapment assignments from `bootstrap` are a separate relationship.
Pair fields do not become numeric model features.

The `mprophet` command accepts the raw `-i/-l/-f/-massList` form above or direct
`-background/-reference/-f` split feature files. It trains on background rows and applies
that model to reference rows through the existing Context mProphet runner. Both engines
require the `.pairs.tsv` companions for direct Context split files; for older split files
without either companion, pass `--allow-legacy-features true`. mProphet output goes to a fresh
`<output-root>/context-mprophet/` directory (`-o` selects the root), so an earlier result
is never overwritten by the CLI.

Raw assay processing also writes `<baseName>_assay.detections.tsv`, preserving the effective assay’s
columns and row order and appending `DetectionStatus` and `DetectionReason`. `DETECTED` means the
assay target was successfully scored before target–decoy competition; it does not mean a confident
identification or a retained target winner. With forced extraction enabled, `NOT_DETECTED` means
there were no applicable MS2 scans in the selected interval. Without forced extraction it can
also mean no valid candidate passed the search criteria. `NO_REFERENCE` means no usable exact
reference was available.
Processing errors fail the run rather than becoming a detection label. An assay peptide absent
from both the source-library precursor catalog and supplied FASTA causes an explicit error with
its row, sequence and charge; Context does not invent a protein assignment.
Missing library references with genuine FASTA matches are predicted through the existing prediction
store and kept in a separate assay-only cache; the shared background library and existing pairings
are unchanged. Unsupported or individually failed predictions receive a specific `NO_REFERENCE`
reason. Predictor initialization or invalid cache/library state remains a run error. A supplement
that conflicts with existing target/search-decoy identities is rejected instead of changing the
run's decoy strategy.

This experimental checkout defaults to scheduled scoring with forced extraction (`RT2`).
For each reference row, the scheduled start and end times are inclusive. They bound both the
MS1 and MS2 scans used for chromatogram extraction and the eligible peak centers. E-values
use the selected scans. Transition refinement determines integration boundaries from the
measured signal. Background searches keep their existing scan coverage.

The target and its matched search decoy use the same schedule. Only a missing candidate gets
a second pass, using the same scans before competition. Losing competition never triggers a retry.
To replay a study arm, put `-Dcontext.study.assay.arm=RT3` before `-jar` for full-gradient
scoring with forced extraction or use `RT1` for scheduled scoring without forced extraction.
The unique bootstrapper-notation workaround retains canonical library identities and rejects ambiguous
matches; it does not fix the bootstrapper’s modification export notation.

For optional XIC inspection, run the separate headless QC entry point with the same prepared
library used by scoring (no prediction is performed by this command):

```bash
java -Djava.awt.headless=true -cp context.jar \
  org.searlelab.context.visualization.XicChartWriter \
  run.dia assay.txt prepared.elib fresh-qc-directory PEPTIDEK
```

Omit peptide arguments to plot every assay row, or supply exact sequences as written in the assay.
Each selected row produces `assay-<row>.pdf`; existing PDFs are refused. These QC filenames do not
change feature/PSM IDs. PDFs show unnormalized precursor/fragment intensities against retention time
in minutes, with the original assay boundaries. Extraction alone does not establish detection or
confidence. The Java writer accepts optional peak boundaries from a caller; the hand-run command
does not infer scored peak boundaries. This entry point is never invoked automatically by scoring.

Existing raw feature caches require a matching pair sidecar, detection report and SHA-256 manifest.
The default uses the same cache identity as explicit `RT2`. Full-gradient caches require explicit
`RT3`. Use a fresh output location to rerun from raw data. Compatible shared
prediction libraries remain reusable. `--allow-legacy-features` does not bypass raw assay coverage
requirements. Direct feature partitioning matches modified sequence and charge regardless of RT,
but does not reconstruct missing candidates or establish raw assay detection coverage.
An interrupted
Context scoring attempt is marked while it runs; on retry, Context preserves its incomplete
outputs, including detection reports and partial partitions for assay runs, in a nearby `.failed-*` directory before generating
new outputs. A lock beside the feature file prevents another invocation from archiving an active
run. Bruker `.d` acquisitions are accepted as directories, and the cache identity hashes their
relative paths and file contents in a stable order.
An unmarked partial or stale cache is rejected. Partitioning retains the best
feature per modified sequence and charge before assigning reference/background populations.
Keep each `.pairs.tsv` beside its feature file when handing
split features to a downstream workflow.
The r5.4 assay feature-parity correction also requires a fresh raw-data output location: r5.3
per-run feature caches are not reused. Compatible shared prediction libraries remain reusable.
Assay scoring now uses the same processing-range stripe set, local window length, fragment
filtering and spectrum scaling as background scoring; weak fallback remains enabled.

JChronologer 1.0.10 bundles PyTorch 2.7.1 native libraries for macOS Apple Silicon, Linux
x86_64, and Windows x86_64. Intel Mac users run raw prediction through the Linux container
described above. Context reports that requirement before loading the prediction model.

If a source/IDE run reports `NoSuchMethodError` for
`LibraryFile.getUniqueTargetPrecursorMetadata()`, its runtime Encyclopedia API differs
from the one Context requires. Context now checks the required methods before prediction
and reports the loaded class's artifact location. Reconcile that runtime/IDE classpath
with `libs/maccoss/encyclopedia/6.12.15/encyclopedia-6.12.15.jar`, then rebuild and relaunch.
The bundled jar's SHA-256 is
`06534c08bfc37f0c954272c09279e8d6f1426399bf74100899f7954ea059087d`.
A version string alone does not establish that two jars have identical APIs. On Windows,
`Get-FileHash <path-to-loaded-jar> -Algorithm SHA256` checks the artifact; Java 17's
`-Xlog:class+load=info` option also reports class origins. Keep the original failure log
when diagnosing a different jar; no predictor fallback can repair this API mismatch.

## ScribeTwo feature scoring over a folder

`scribe-features` keeps its positional single-acquisition syntax and also accepts a named folder mode:

```bash
java -jar context.jar scribe-features \
  --dia-folder input_runs \
  --library library.elib \
  --fasta database.fasta \
  --output-directory scribe_results \
  --start-seed 1 \
  --end-seed 10
```

Folder mode looks only at immediate `.dia` files. By default it matches `_masked` followed by the seed and
pairs each acquisition with a readable `.txt` file having the same basename. For example,
`sample_masked1_assay.dia` pairs with `sample_masked1_assay.txt`. The seed range is inclusive and defaults
to 1 through 100.

Use `--input-prefix` to replace `_masked` with literal text. Regular-expression characters are not special:

```bash
java -jar context.jar scribe-features \
  --dia-folder input_runs \
  --library library.elib \
  --fasta database.fasta \
  --output-directory scribe_results \
  --start-seed 1 --end-seed 10 \
  --input-prefix _bootstrap
```

This matches names such as `sample_bootstrap1_assay.dia`. Context validates the complete seed range and
all assay schedules before starting Scribe. Each acquisition writes under
`scribe_results/<acquisition-basename>/`. Processing continues after an individual scoring failure, retains
successful outputs, prints an ordered summary, and makes the overall command fail if any seed failed.

Scribe settings can be appended as normal single-dash property/value pairs, for example
`-numberOfThreadsUsed 2 -adjustTolerances true`. Use `scribe-context` with the same arguments to additionally
train the final background LDA and apply it to the reference features.

## Simulated assays with `bootstrap`

```text
java -jar context.jar bootstrap <library> <acquisition.dia> [seeds] [peptides] [rt-half-window-min] [mz-half-window] [entrapments-per-target]
```

Only the library and acquisition are required; the defaults are 1 seed, 100 peptides, 0.5 min, 1.0 m/z,
and 1 entrapment per target. For each seed from 1 to `seeds`, it draws target precursors from the library,
assigns entrapment peptides, and writes `<acquisition>_masked<seed>_assay.dia`, `_assay.txt`, and
`_entrapment_assignments.tsv` next to the acquisition. Each seed starts its own deterministic random stream;
replacement targets continue that stream rather than restarting at another seed. Outputs made before
this fix change only if replacement rounds occurred (identified by "Only found … entrapment peptides"
log messages); regenerate those outputs when using seeds as replicate assays.

The acquisition should use narrow (1-2 m/z) MS2 isolation windows, as in PRM. `bootstrap` checks the
acquisition before loading the library and prints a warning when its widest window is larger than 2 m/z; it still
runs, but with wider windows some scheduled targets may have no MS2 spectra in the masked file.

Entrapments are library precursors near each target's precursor m/z. Candidates are searched within
±10 ppm, then ±20, 40, 80, 160, 320, 640, and 1000 ppm (inclusive), and the closest eligible precursors
are chosen first (equal distances: lower m/z, then library order). A candidate is eligible when it has
the target's charge, is not a target or an entrapment already used in that seed, and its RT window does
not overlap, with one extra RT half-window of buffer, the window of any target within 11 m/z half-windows
(11 m/z by default). A target that cannot get enough entrapments by 1000 ppm is replaced. Bootstrap
outputs made with versions from 2026-09-05 until this rule was restored chose entrapments without the m/z
window; regenerate them.

### Opt-in window-aware assays

```sh
java -jar context.jar bootstrap library.elib acquisition.dia \
  --window-mode m1 --max-concurrent-peptides 20 --output-directory results/m1 \
  --seeds 3 --peptides 101 --rt-half-window-min 0.5 --entrapments-per-target 3
```

Use `m1-edge03` with a fresh directory for the second mode. Both modes require the precursor and
its calculated M+1 isotope in one recorded MS2 window with scans within the target's schedule.
`m1-edge03` also requires 0.3 m/z or more between the precursor and the nearer window edge.
When several recorded windows qualify, the most centered precursor wins, then the lower edges.
Matching scans from all fractions are eligible for copying. Schedules use the library RT apex
and a fixed half-width of 0.5 min by default. A target's measured peak must fit inside its schedule.
The required concurrency cap counts simultaneous target peptides across all fractions, including
touching schedule endpoints and peptides in the same isolation window. The example cap is a test setting.

Both roles exclude entries with missing or invalid peak bounds or a library RT outside those bounds.
Entrapments come from target-library entries, share the assigned target's charge, and fall within
±1000 ppm inclusive. Modified sequences are unique across the assay. An entrapment is excluded if
its precursor lies inside any selected target's stored mass window expanded by 0.25 m/z per side
and its fixed interval or measured peak overlaps that target's schedule expanded by 0.25 min per side.
The chosen targets, recorded windows and schedules alone determine which scans are copied.

Use named options exclusively after the two input paths. Run `bootstrap --help` for defaults and
the three work limits. An entrapment count of zero generates a target-only assay. The output
directory must be fresh. Complete seeds publish the same three assay files and a
`_run_summary.tsv` with options, exclusions, selection effort, concurrency and retained scan counts.
A seed with incomplete selection publishes a summary with its status. The command exits with a
failure if any seed fails and keeps completed seeds. Search limits mean the allotted work ran out.
`NO_COMPLETE_MATCHING_FOR_TARGET_SET` in the assignment status means that the complete matching
search found no full assignment for that particular target set.


### Bootstrap capacity probe

```sh
java -jar context.jar bootstrap-capacity library.elib acquisition.dia m1 20 capacity-m1.tsv \
  500 2 3 1000,5000,25000,100000,250000,1000000
```

`BootstrapCapacityProbe` reads one acquisition and library and traces the same target-row draws,
window eligibility and greedy admission rule used before the first entrapment assignment.
Use `m1-edge03` and a separate TSV to compare the stricter edge rule. The positional settings
after the mode are the combined-fraction cap, a new output TSV, requested targets, RT half-width
in minutes, seed count and increasing draw checkpoints. The last four have the defaults shown
above. The cap is a required test setting.

The TSV records cumulative unique rows and eligible modified sequences visited, admitted targets,
peak concurrency and draws rejected by the cap. It records the first draw that reached the cap,
and the first draw at which all
eligible rows or sequences were visited and the first draw that reached the requested target count.
An empty first-draw field means the event had yet to occur at that checkpoint. Draws sample rows
with replacement. Visiting all eligible sequences can precede visiting all their rows, since a
sequence can have distinct schedules across rows. After reaching the target count, the probe
keeps measuring library coverage with the accepted schedule fixed.

A flat admitted-target count can occur while library coverage continues to grow. The result
describes this seed's greedy schedule and settings. The probe writes a TSV, with no assay files
or entrapment assignment.

## All commands

```text
java -jar context.jar <command> -h
```

| command | what it does |
|---------|--------------|
| `percolator` | train Percolator on the background, apply it to the reference |
| `mprophet` | train an mProphet LDA on the background, apply it to the reference |
| `decoys` | add entrapment decoys to a mass list |
| `features` | score an acquisition and split the features, without running an engine |
| `features-folder` | score paired seeded DIA and assay-schedule files in a folder |
| `scribe-features` | run ScribeTwo feature scoring for one acquisition or a seeded folder |
| `scribe-context` | run ScribeTwo feature scoring plus final Context LDA training |
| `bootstrap` | build a simulated targeted assay from a library |
| `bootstrap-capacity` | trace target scheduling and library coverage across draws |

Cache naming migration: new raw runs use `.context.sha256`, `.context.inprogress`,
and `.context.lock`. Raw runs no longer write a per-run `run_context_<identity>.elib`; the
working library is shared under `prediction-cache/working-libraries/`. A raw feature cache made
before the shared working library fails with "identity differs" and is not moved or deleted; move
its feature outputs aside to regenerate. Older caches are not renamed or reused automatically. Keep older outputs intact and regenerate
raw features in a fresh workspace (including a separate acquisition copy). Existing
split feature files with valid `.pairs.tsv` companions remain accepted. Do not run
older and newer versions against the same acquisition concurrently: their output
locks have different names.
