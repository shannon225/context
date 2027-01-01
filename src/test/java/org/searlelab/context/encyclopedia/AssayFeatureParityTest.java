package org.searlelab.context.encyclopedia;

import static org.junit.Assert.*;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.LinkedBlockingQueue;

import org.junit.Test;
import edu.washington.gs.maccoss.encyclopedia.algorithms.library.EncyclopediaTwoDecoyStrategy;
import edu.washington.gs.maccoss.encyclopedia.filereaders.MatchedDecoyAssessment;
import org.searlelab.context.xic.StudyAssayPolicy;
import edu.washington.gs.maccoss.encyclopedia.algorithms.library.PeptideCentricScoringResult;
import edu.washington.gs.maccoss.encyclopedia.algorithms.library.PeptideCentricSupportEvidence;
import org.searlelab.context.datastructures.IsolationWindow;
import org.searlelab.context.xic.AssayCandidateTracker;
import org.searlelab.msrawjava.io.StripeFileInterface;
import org.searlelab.msrawjava.model.FragmentScan;
import org.searlelab.msrawjava.model.Range;
import org.searlelab.msrawjava.model.PrecursorScan;

import edu.washington.gs.maccoss.encyclopedia.algorithms.AbstractScoringResult;
import edu.washington.gs.maccoss.encyclopedia.algorithms.ScoredPSM;
import edu.washington.gs.maccoss.encyclopedia.algorithms.library.EncyclopediaTwoScoringFactory;
import edu.washington.gs.maccoss.encyclopedia.datastructures.LibraryEntry;
import edu.washington.gs.maccoss.encyclopedia.datastructures.PrecursorScanMap;
import edu.washington.gs.maccoss.encyclopedia.filereaders.SearchParameterParser;
import edu.washington.gs.maccoss.encyclopedia.utils.massspec.FragmentIon;
import edu.washington.gs.maccoss.encyclopedia.utils.massspec.PeptideUtils;

public class AssayFeatureParityTest {
    // Same ion selection and scan spacing as the original PEPTIDEK parity fixture below.
    private static final class AdmissionFixture {
        final edu.washington.gs.maccoss.encyclopedia.datastructures.SearchParameters p =
                SearchParameterParser.getDefaultParametersObject();
        final EncyclopediaTwoScoringFactory nativeFactory = new EncyclopediaTwoScoringFactory(p);
        final Range range = new Range(499,501);
        final ArrayList<FragmentScan> scans = new ArrayList<>();
        final ArrayList<PrecursorScan> ms1 = new ArrayList<>();
        final LibraryEntry target = entry("PEPTIDEK", false);
        final LibraryEntry decoy = entry("WWWWWWWWWWK", true);

        LibraryEntry entry(String sequence, boolean reverse) {
            var ions = Arrays.stream(PeptideUtils.getPeptideModel(sequence, p.getAAConstants())
                    .getPrimaryIonObjects(p.getFragType(), (byte) 2, true))
                    .filter(ion -> ion.getMass() > 250).limit(8).toArray(FragmentIon[]::new);
            var masses = FragmentIon.getMasses(ions);
            Arrays.sort(masses);
            float[] predicted = new float[masses.length];
            Arrays.fill(predicted, 1);
            return new LibraryEntry("synthetic", new HashSet<>(), 500, (byte) 2, sequence, 1,
                    140, 1, masses, predicted, Optional.empty(), p.getAAConstants()) {
                @Override public boolean isDecoy() { return reverse; }
            };
        }

        AdmissionFixture(int targetIons, int decoyIons, int center, boolean discordant) {
            this(targetIons,decoyIons,center,discordant,false);
        }

        AdmissionFixture(int targetIons, int decoyIons, int center, boolean discordant, boolean impulse) {
            double[] masses = java.util.stream.DoubleStream.concat(
                    Arrays.stream(target.getMassArray()).limit(targetIons),
                    Arrays.stream(decoy.getMassArray()).limit(decoyIons)).distinct().sorted().toArray();
            for (int i=0; i<81; i++) {
                float value = impulse && i!=center ? 0 : (float) Math.exp(-Math.pow(i-center,2)/64.0);
                float[] signal = new float[masses.length];
                Arrays.fill(signal, value);
                if (discordant) signal[2] = (float) Math.exp(-Math.pow(i-center-16,2)/64.0);
                scans.add(new FragmentScan("synthetic","scan"+i,i,500,100+i,1,null,
                        499,501,masses,signal,new float[masses.length],(byte)2,100,2000));
                ms1.add(new PrecursorScan("ms1"+i,i,100+i,1,100,2000,null,
                        new double[]{500,500.5016774},new float[]{value,value/2},null));
            }
        }

        AbstractScoringResult score(String arm) {
            var queue = new LinkedBlockingQueue<AbstractScoringResult>();
            var entries = new ArrayList<>(List.of(target));
            var scorer = nativeFactory.getLibraryScorer(null);
            var precursors = new PrecursorScanMap(ms1);
            if (arm.startsWith("native")) {
                nativeFactory.getScoringTask(scorer, entries, scans, range, 1, precursors, queue, arm.equals("native")).call();
            } else {
                new EncyclopediaTwoPointOneScoringTask(scorer,entries,scans,range,1,precursors,queue,p,
                        null,new Range(100,180),false,StudyAssayPolicy.resolve(arm),null,null).call();
            }
            return queue.remove();
        }
    }

    @Test public void nativeMainPassMatchesRawAdmissionAtThresholdAndEdges() {
        for (int center : new int[]{40,0,80}) {
            for (int count : new int[]{2,3,4}) {
                var f = new AdmissionFixture(count,0,center,false);
                assertEquals(3,f.p.getPeptideCentricAdmissionMinimum(true));
                var expected = (PeptideCentricScoringResult) f.score("native");
                var actual = f.score("PC2");
                System.out.println("FIXTURE center="+center+" raw="+count+" native="+expected.hasScoredResults()
                        +" PC2="+actual.hasScoredResults());
                assertEquals(count>=3,expected.hasScoredResults());
                assertEquals(expected.hasScoredResults(),actual.hasScoredResults());
                if (expected.hasScoredResults()) {
                    var winner = expected.getGoodMSMSCandidates().get(0);
                    var candidate = actual.getGoodMSMSCandidates().get(0);
                    assertEquals(winner.getMSMS().getSpectrumIndex(),candidate.getMSMS().getSpectrumIndex());
                    System.out.println("FIXTURE selected scan="+candidate.getMSMS().getSpectrumIndex()
                            +" primary="+candidate.getPrimaryScore());
                    assertEquals(winner.getPrimaryScore(),candidate.getPrimaryScore(),0);
                    int raw = Arrays.asList(PeptideCentricSupportEvidence.header().split("\t")).indexOf("raw_positive_at_center");
                    assertEquals(count,Integer.parseInt(expected.getSupport(winner).toTSV("test",false).split("\t")[raw]));
                }
            }
        }
    }

    @Test public void exactZeroFlanksCannotQualifyOnAZeroScoreTie() {
        for (int center : new int[]{0,80}) {
            var f = new AdmissionFixture(3,0,center,false,true);
            var expected = f.score("native");
            var actual = f.score("PC2");
            assertEquals(expected.hasScoredResults(),actual.hasScoredResults());
            if (actual.hasScoredResults()) {
                assertEquals(center,expected.getScoredMSMS().getMSMS().getSpectrumIndex());
                assertEquals(center,actual.getScoredMSMS().getMSMS().getSpectrumIndex());
            }
            System.out.println("FIXTURE impulse="+center+" native="+expected.hasScoredResults()
                    +" PC2="+actual.hasScoredResults());
        }
    }

    @Test public void discordantFragmentsSeparateMainPassFromPrealignment() {
        var f = new AdmissionFixture(3,0,40,true);
        for (var arm : List.of("native","native-prealignment","RT1","PC2")) {
            var result = f.score(arm);
            System.out.println("FIXTURE discordant "+arm+" "+(result.hasScoredResults()
                    ? result.getGoodMSMSCandidates().get(0).getMSMS().getSpectrumIndex()+" corr="+result.getGoodMSMSCandidates().get(0).getAuxScores()[6]
                    : "rejected"));
            assertEquals(arm.equals("native") || arm.equals("PC2"),result.hasScoredResults());
            if (result.hasScoredResults()) {
                var winner=result.getGoodMSMSCandidates().get(0);
                assertEquals(39,winner.getMSMS().getSpectrumIndex());
                assertEquals(2,winner.getAuxScores()[6],0);
            }
        }
    }

    @Test public void missingMs1RemainsAnAssaySpecificDifference() {
        var f = new AdmissionFixture(4,0,40,false);
        f.ms1.clear();
        var failure = assertThrows(edu.washington.gs.maccoss.encyclopedia.utils.EncyclopediaException.class,
                () -> f.score("native"));
        assertTrue(failure.getCause() instanceof ArrayIndexOutOfBoundsException);
        var assay = f.score("PC2");
        assertTrue(assay.hasScoredResults());
        for (float value : assay.getGoodMSMSCandidates().get(0).getAuxScores()) assertTrue(Float.isFinite(value));
    }

    private static StripeFileInterface raw(AdmissionFixture fixture) {
        return (StripeFileInterface) Proxy.newProxyInstance(AssayFeatureParityTest.class.getClassLoader(),
                new Class<?>[]{StripeFileInterface.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getPrecursors" -> new ArrayList<>(fixture.ms1);
                    case "getOriginalFileName" -> "fixture.dia";
                    default -> throw new AssertionError(method.getName());
                });
    }

    private static AbstractScoringResult dispatch(AdmissionFixture f, AssayCandidateTracker tracker, PeakEvidenceWriter audit) {
        var factory = new ContextEncyclopediaScoringFactory(f.p,null,tracker,raw(f));
        factory.setEvidence(audit);
        var queue = new LinkedBlockingQueue<AbstractScoringResult>();
        factory.getScoringTask(factory.getLibraryScorer(null),new ArrayList<>(List.of(f.target,f.decoy)),f.scans,
                f.range,1,new PrecursorScanMap(f.ms1),queue).call();
        assertEquals(1,queue.size());
        return queue.remove();
    }

    private static AssayCandidateTracker tracker(AdmissionFixture f, boolean trap) {
        return new AssayCandidateTracker(List.of(new IsolationWindow("PEPTIDEK",500,(byte)2,100,180,trap)),f.p);
    }

    private static void restore(String key, String previous) {
        if (previous==null) System.clearProperty(key); else System.setProperty(key,previous);
    }

    @Test public void narrowerPeakSelectionRestrictsCentersWithoutCroppingExtraction() {
        // Exercise the two gates independently. The bootstrap policy gives them identical bounds.
        var f = new AdmissionFixture(4,0,40,false);
        var row = tracker(f,false).rows().get(0);
        var observed = new ArrayList<ScoredPSM>();
        var extracted = new HashSet<Float>();
        new EncyclopediaTwoPointOneScoringTask(f.nativeFactory.getLibraryScorer(null),
                new ArrayList<>(List.of(f.target)),f.scans,f.range,1,new PrecursorScanMap(f.ms1),
                new LinkedBlockingQueue<>(),f.p,observed::addAll,new Range(120,120),true,
                StudyAssayPolicy.SCHEDULED_WITH_FORCED_EXTRACTION,row,null) {
            @Override public edu.washington.gs.maccoss.encyclopedia.utils.Pair<double[],float[]> extract(
                    org.searlelab.msrawjava.model.Spectrum spectrum, FragmentIon[] ions) {
                extracted.add(((FragmentScan)spectrum).getScanStartTime());
                return super.extract(spectrum,ions);
            }
        }.call();
        assertEquals(81,extracted.size());
        assertEquals(1,observed.size());
        assertEquals(120,observed.get(0).getMSMS().getScanStartTime(),0);
    }

    @Test public void scheduledSearchAndRetryMatchCroppedInputWhileBackgroundKeepsThePeak() {
        String key = "context.study.assay.arm";
        String old = System.clearProperty(key);
        try {
            var window = new IsolationWindow("PEPTIDEK",500,(byte)2,100,150,false);
            for (int ions : new int[]{1,4}) {
                // Weak in-window peak at 125 s, stronger eight-ion peak at 165 s.
                var f = new AdmissionFixture(8,0,65,false);
                var local = new AdmissionFixture(ions,0,25,false);
                for (int i=0; i<=50; i++) {
                    f.scans.set(i,local.scans.get(i));
                    f.ms1.set(i,local.ms1.get(i));
                }
                var scheduled = new AssayCandidateTracker(List.of(window),f.p);
                var winner = dispatch(f,scheduled,null).getScoredMSMS();
                var row = scheduled.rows().get(0);
                assertTrue(winner.getMSMS().getScanStartTime() <= window.getRtMax());
                assertTrue(scheduled.evidence(row,f.decoy).forced());
                assertEquals(ions == 1,scheduled.evidence(row,f.target).forced());
                assertEquals(ions == 4,scheduled.evidence(row,f.target).searched());
                if (ions == 4) {
                    assertTrue(scheduled.evidence(row,f.target).retained());
                    assertEquals(125,winner.getMSMS().getScanStartTime(),0);
                    var bg = dispatch(f,null,null).getScoredMSMS();
                    assertTrue(bg.getMSMS().getScanStartTime() > window.getRtMax());
                }
                System.setProperty(key,"RT3");
                var full = dispatch(f,new AssayCandidateTracker(List.of(window),f.p),null).getScoredMSMS();
                assertEquals(165,full.getMSMS().getScanStartTime(),0);
                System.clearProperty(key);
                f.scans.removeIf(scan -> scan.getScanStartTime() > window.getRtMax());
                f.ms1.removeIf(scan -> scan.getScanStartTime() > window.getRtMax());
                var cropped = dispatch(f,new AssayCandidateTracker(List.of(window),f.p),null).getScoredMSMS();
                assertEquals(cropped.getLibraryEntry().isDecoy(),winner.getLibraryEntry().isDecoy());
                assertEquals(cropped.getMSMS().getSpectrumIndex(),winner.getMSMS().getSpectrumIndex());
                assertEquals(cropped.getPrimaryScore(),winner.getPrimaryScore(),0);
                assertArrayEquals(cropped.getAuxScores(),winner.getAuxScores(),0);
                System.out.println("SCHEDULED ions="+ions+" winnerRT="+winner.getMSMS().getScanStartTime()
                        +" fullRT="+full.getMSMS().getScanStartTime()+" target="+scheduled.evidence(row,f.target));
            }
        } finally { restore(key,old); }
    }

    @Test public void bothPopulationsAndBothLabelsUseOrdinaryAdmissionAndOnlyAssaysRetry() {
        String key="context.study.assay.arm";
        String old=System.getProperty(key);
        try {
            for (var arm : List.of(StudyAssayPolicy.PC2,StudyAssayPolicy.PC3)) {
                System.setProperty(key,arm.name());
                for (int targets : new int[]{0,4}) for (int decoys : new int[]{0,4}) {
                    var f = new AdmissionFixture(targets,decoys,40,false);
                    var bg = dispatch(f,null,null);
                    assertEquals(targets+decoys>0,bg.hasScoredResults());
                    if (targets!=decoys) assertEquals(targets==0,bg.getEntry().isDecoy());
                    for (boolean trap : new boolean[]{false,true}) {
                        var tracker = tracker(f,trap);
                        var result = dispatch(f,tracker,null);
                        var row = tracker.rows().get(0);
                        var target = tracker.evidence(row,f.target);
                        var decoy = tracker.evidence(row,f.decoy);
                        assertEquals(targets>0,target.searched());
                        assertEquals(decoys>0,decoy.searched());
                        assertEquals(arm.allowForcedExtraction && targets==0,target.forced());
                        assertEquals(arm.allowForcedExtraction && decoys==0,decoy.forced());
                        assertEquals(arm.allowForcedExtraction || targets+decoys>0,result.hasScoredResults());
                        assertEquals(result.size(),(target.retained()?1:0)+(decoy.retained()?1:0));
                        if (!arm.allowForcedExtraction && targets!=decoys) assertEquals(targets==0,result.getEntry().isDecoy());
                        if (bg.hasScoredResults()) {
                            assertEquals(bg.getEntry().isDecoy(),result.getEntry().isDecoy());
                            assertEquals(bg.getScoredMSMS().getMSMS().getSpectrumIndex(),result.getScoredMSMS().getMSMS().getSpectrumIndex());
                            assertArrayEquals(bg.getScoredMSMS().getAuxScores(),result.getScoredMSMS().getAuxScores(),0);
                        }
                        var detection=tracker.detection(row,null,81,arm);
                        if (!target.scored()) assertEquals("NO_VALID_SEARCH_CANDIDATE",detection.reason());
                        else assertEquals(!target.retained(),detection.reason().contains("TDC_LOSER"));
                        if (!trap) System.out.println("FIXTURE "+arm+" ions="+targets+"/"+decoys+" winner="
                                +(result.hasScoredResults() ? result.getEntry().isDecoy()?"decoy":"target" : "none")
                                +" target="+detection.reason());
                    }
                }
            }
        } finally { restore(key,old); }
    }

    @Test public void missingOrInvalidAssignmentsCannotEnterCompetition() {
        var f = new AdmissionFixture(4,0,40,false);
        String key="context.study.assay.arm";
        String old=System.setProperty(key,"PC2");
        try {
            var factory = new ContextEncyclopediaScoringFactory(f.p);
            factory.requireStudyStrategy(EncyclopediaTwoDecoyStrategy.resolve(
                    new MatchedDecoyAssessment(true,true,40,40,0,0),0));
            for (var invalid : List.of(MatchedDecoyAssessment.unavailable(),
                    new MatchedDecoyAssessment(true,true,40,39,0,1))) {
                assertThrows(IllegalStateException.class, () -> factory.requireStudyStrategy(
                        EncyclopediaTwoDecoyStrategy.resolve(invalid,0)));
            }
            var queue = new LinkedBlockingQueue<AbstractScoringResult>();
            for (var entries : List.of(List.of(f.target),List.of(f.target,f.target),List.of(f.decoy,f.target))) {
                assertThrows(IllegalStateException.class, () -> factory.getScoringTask(factory.getLibraryScorer(null),
                        new ArrayList<>(entries),f.scans,f.range,1,new PrecursorScanMap(f.ms1),queue));
            }
            var assayFactory = new ContextEncyclopediaScoringFactory(f.p,null,tracker(f,false),raw(f));
            assertThrows(IllegalStateException.class, () -> assayFactory.getScoringTask(assayFactory.getLibraryScorer(null),
                    new ArrayList<>(List.of(f.target)),f.scans,f.range,1,new PrecursorScanMap(f.ms1),queue));
            assertTrue(queue.isEmpty());
        } finally { restore(key,old); }
    }

    @Test public void brokenDecoyAfterTargetScoringCannotAwardAWinOrNonDetection() {
        String key="context.study.assay.arm";
        String old=System.setProperty(key,"PC2");
        try {
            var f = new AdmissionFixture(4,0,40,false);
            var tracker = tracker(f,false);
            var row = tracker.rows().get(0);
            var factory = new ContextEncyclopediaScoringFactory(f.p,null,tracker,raw(f));
            var queue = new LinkedBlockingQueue<AbstractScoringResult>();
            // The assigned decoy has no usable library ions. This differs from a valid spectrum with no matching peak.
            var broken = new LibraryEntry("synthetic",new HashSet<>(),500,(byte)2,"WWWWWWWWWWK",1,140,1,
                    new double[]{1},new float[]{1},Optional.empty(),f.p.getAAConstants()) {
                @Override public boolean isDecoy() { return true; }
            };
            var worker = factory.getScoringTask(factory.getLibraryScorer(null),new ArrayList<>(List.of(f.target,broken)),
                    f.scans,f.range,1,new PrecursorScanMap(f.ms1),queue);
            Throwable cause = assertThrows(edu.washington.gs.maccoss.encyclopedia.utils.EncyclopediaException.class,worker::call);
            while (cause.getCause()!=null) cause=cause.getCause();
            assertTrue(cause.toString(),cause.getMessage().contains("No scoring ions for study entry WWWWWWWWWWK"));
            assertTrue(queue.isEmpty());
            assertFalse(tracker.evidence(row,f.target).retained());
            assertThrows(IllegalStateException.class, () -> tracker.detection(row,null,81,StudyAssayPolicy.PC2));
            assertEquals("NO_REFERENCE",tracker.detection(row,"NO_EXACT_REFERENCE",81,StudyAssayPolicy.PC2).status());
            assertEquals("NO_APPLICABLE_MS2_SCANS",tracker.detection(row,null,0,StudyAssayPolicy.PC2).reason());
        } finally { restore(key,old); }
    }

    @org.junit.Rule public org.junit.rules.TemporaryFolder folder = new org.junit.rules.TemporaryFolder();

    @Test public void rejectedAndAcceptedDecisionsAreSeparateFromWinnerEvidence() throws Exception {
        String arm="context.study.assay.arm", enabled="context.study.peakEvidence";
        String old=System.setProperty(arm,"PC3"), prior=System.setProperty(enabled,"true");
        var file=new java.io.File(folder.getRoot(),"fixture");
        try {
            var f = new AdmissionFixture(3,0,40,true);
            try (var audit = new PeakEvidenceWriter(file)) {
                audit.record(dispatch(f,tracker(f,true),audit),raw(f));
                audit.record(dispatch(f,null,audit),raw(f));
            }
            try (var input = new java.util.zip.GZIPInputStream(java.nio.file.Files.newInputStream(
                    java.nio.file.Path.of(file+".admission.tsv.gz")))) {
                var lines = new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).lines().skip(1)
                        .map(line -> line.split("\t")).toList();
                assertTrue(lines.stream().allMatch(r -> r[17].equals("PEPTIDEK")));
                for (String row : List.of("0","1")) {
                    assertTrue(lines.stream().anyMatch(r -> r[0].equals(row) && r[3].equals("1") && r[7].equals("39")
                            && r[11].equals("2") && r[13].equals("false") && r[14].equals("3") && r[16].equals("true")));
                    assertTrue(lines.stream().anyMatch(r -> r[0].equals(row) && r[3].equals("-1")
                            && r[9].equals("ordinary") && r[16].equals("false")));
                }
                var retries=lines.stream().filter(r -> r[9].equals("fallback")).toList();
                assertFalse(retries.isEmpty());
                assertTrue(retries.stream().allMatch(r -> r[0].equals("1") && r[3].equals("-1")));
            }
        } finally { restore(arm,old); restore(enabled,prior); }
    }

    @Test public void fullRunAssayAndBackgroundProduceIdenticalFeatures() {
        var p = SearchParameterParser.getDefaultParametersObject();
        var aa = p.getAAConstants();
        var ions = Arrays.stream(PeptideUtils.getPeptideModel("PEPTIDEK", aa)
                .getPrimaryIonObjects(p.getFragType(), (byte) 2, true))
                .filter(ion -> ion.getMass() > 250).limit(8).toArray(FragmentIon[]::new);
        var masses = FragmentIon.getMasses(ions); Arrays.sort(masses);
        var predicted = new float[masses.length]; Arrays.fill(predicted, 1);
        var entry = new LibraryEntry("synthetic", new HashSet<>(), 500, (byte) 2, "PEPTIDEK", 1,
                140, 1, masses, predicted, Optional.empty(), aa);
        var scans = new ArrayList<FragmentScan>();
        var ms1 = new ArrayList<PrecursorScan>();
        for (int i = 0; i < 81; i++) {
            var intensity = new float[masses.length];
            Arrays.fill(intensity, (float) Math.exp(-Math.pow(i - 40, 2) / 64.0));
            // One reference fragment has no acquired signal and must be filtered equally.
            intensity[0] = 0;
            scans.add(new FragmentScan("synthetic", "scan" + i, i, 500, 100 + i, 1, null,
                    499, 501, masses, intensity, new float[masses.length], (byte) 2, 100, 2000));
            ms1.add(new PrecursorScan("ms1" + i, i, 100 + i, 1, 100, 2000, null,
                    new double[] {500, 500.5016774}, new float[] {intensity[1], intensity[1] / 2}, null));
        }
        var baseline = new ArrayList<ScoredPSM>();
        var assay = new ArrayList<ScoredPSM>();
        var scorer = new EncyclopediaTwoScoringFactory(p).getLibraryScorer(null);
        for (boolean assayMode : new boolean[] {false, true}) {
            new EncyclopediaTwoPointOneScoringTask(scorer, new ArrayList<>(List.of(entry)), scans,
                    new Range(499, 501), 1, new PrecursorScanMap(ms1),
                    new LinkedBlockingQueue<AbstractScoringResult>(), p,
                    assayMode ? assay::addAll : baseline::addAll,
                    assayMode ? new Range(-Float.MAX_VALUE, Float.MAX_VALUE) : null, false).call();
        }
        var nativeQueue = new LinkedBlockingQueue<AbstractScoringResult>();
        new edu.washington.gs.maccoss.encyclopedia.algorithms.library.EncyclopediaTwoPointOneScoringTask(
                scorer, new ArrayList<>(List.of(entry)), scans, new Range(499,501), 1,
                new PrecursorScanMap(ms1), nativeQueue, p, true).call();
        var nativeResult = nativeQueue.remove();
        assertEquals(1,nativeResult.getGoodMSMSCandidates().size());
        var nativeWinner = nativeResult.getGoodMSMSCandidates().get(0);
        assertFalse("Fixture must exercise normally gated candidates, not just fallback", baseline.isEmpty());
        assertEquals(baseline.size(), assay.size());
        var best = baseline.stream().max(java.util.Comparator.comparingDouble(ScoredPSM::getPrimaryScore)).orElseThrow();
        assertEquals(nativeWinner.getMSMS().getSpectrumIndex(),best.getMSMS().getSpectrumIndex());
        System.out.println("Native main pass and adapter fixture scores " + nativeWinner.getPrimaryScore()
                + " / " + best.getPrimaryScore() + " pre-trim Context count " + baseline.size());
        for (int i = 0; i < baseline.size(); i++) {
            assertEquals(baseline.get(i).getMSMS().getScanStartTime(), assay.get(i).getMSMS().getScanStartTime(), 0);
            assertEquals(baseline.get(i).getPrimaryScore(), assay.get(i).getPrimaryScore(), 0);
            assertArrayEquals(baseline.get(i).getAuxScores(), assay.get(i).getAuxScores(), 0);
        }
    }

    @Test public void evidenceSurvivesRemappingAndTrimming() {
        String key="context.study.peakEvidence";
        String old=System.setProperty(key,"true");
        try {
            searchedAndForcedCandidatesCompeteOnBothSidesWithoutSecondChances();
            fullRunAssayAndBackgroundProduceIdenticalFeatures();
        } finally {
            if (old==null) System.clearProperty(key);
            else System.setProperty(key,old);
        }
    }

    @Test public void searchedAndForcedCandidatesCompeteOnBothSidesWithoutSecondChances() {
        var p = SearchParameterParser.getDefaultParametersObject();
        var aa = p.getAAConstants();
        var ions = Arrays.stream(PeptideUtils.getPeptideModel("PEPTIDEK", aa)
                .getPrimaryIonObjects(p.getFragType(), (byte) 2, true))
                .filter(ion -> ion.getMass() > 250).limit(8).toArray(FragmentIon[]::new);
        var masses = FragmentIon.getMasses(ions); Arrays.sort(masses);
        var intensity = new float[masses.length]; Arrays.fill(intensity, 1);
        var target = new LibraryEntry("synthetic", new HashSet<>(), 500, (byte) 2, "PEPTIDEK", 1,
                140, 1, masses, intensity, Optional.empty(), aa);
        // Distinct synthetic fragment masses isolate which side passes the normal gate.
        var decoyIons = Arrays.stream(PeptideUtils.getPeptideModel("WWWWWWWWWWK", aa)
                .getPrimaryIonObjects(p.getFragType(), (byte) 2, true))
                .filter(ion -> ion.getMass() > 250).limit(8).toArray(FragmentIon[]::new);
        var decoyMasses = FragmentIon.getMasses(decoyIons); Arrays.sort(decoyMasses);
        var decoy = new LibraryEntry("synthetic", new HashSet<>(), 500, (byte) 2, "WWWWWWWWWWK", 1,
                140, 1, decoyMasses, intensity, Optional.empty(), aa) {
            @Override public boolean isDecoy() { return true; }
        };
        for (boolean targetSearched : new boolean[] {true, false}) {
            var searched = targetSearched ? target : decoy;
            var forced = targetSearched ? decoy : target;
            var scans = new ArrayList<FragmentScan>();
            for (int i = 0; i < 81; i++) {
                float[] values = new float[searched.getMassArray().length];
                Arrays.fill(values, (float) Math.exp(-Math.pow(i - 40, 2) / 64.0));
                scans.add(new FragmentScan("synthetic", "scan" + i, i, 500, 100 + i, 1, null,
                        499, 501, searched.getMassArray(), values, new float[values.length], (byte) 2, 100, 2000));
            }
            var tracker = new AssayCandidateTracker(List.of(new IsolationWindow("PEPTIDEK", 500,
                    (byte) 2, 200, 202, false)), p);
            var row = tracker.rows().get(0);
            var queue = new LinkedBlockingQueue<AbstractScoringResult>();
            new org.searlelab.context.xic.AssayScoringTask(new EncyclopediaTwoScoringFactory(p).getLibraryScorer(null),
                    new ArrayList<>(List.of(target, decoy)), scans, new Range(499, 501), 1,
                    new PrecursorScanMap(new ArrayList<>()), queue, p, tracker, row, null,
                    StudyAssayPolicy.FULL_GRADIENT_WITH_FORCED_EXTRACTION).call();
            assertTrue("Expected normally gated candidate: " + targetSearched, tracker.evidence(row, searched).searched());
            assertFalse("Searched candidates must not be forced again", tracker.evidence(row, searched).forced());
            assertTrue("Expected missing counterpart to be forced: " + targetSearched, tracker.evidence(row, forced).forced());
            assertEquals(1, queue.size());
            assertEquals("DETECTED", tracker.detection(row, null, scans.size()).status());
            assertNotEquals(tracker.evidence(row, target).retained(), tracker.evidence(row, decoy).retained());
            // Same actual scans and normal scoring; only the missing-candidate fallback differs.
            for (var policy : List.of(StudyAssayPolicy.SCHEDULED_WITHOUT_FORCED_EXTRACTION,
                    StudyAssayPolicy.SCHEDULED_WITH_FORCED_EXTRACTION)) {
                var bounded = new AssayCandidateTracker(List.of(new IsolationWindow("PEPTIDEK", 500,
                        (byte) 2, 100, 180, false)), p);
                var boundedRow = bounded.rows().get(0);
                var boundedQueue = new LinkedBlockingQueue<AbstractScoringResult>();
                new org.searlelab.context.xic.AssayScoringTask(new EncyclopediaTwoScoringFactory(p).getLibraryScorer(null),
                        new ArrayList<>(List.of(target, decoy)), scans, new Range(499, 501), 1,
                        new PrecursorScanMap(new ArrayList<>()), boundedQueue, p, bounded, boundedRow, null, policy).call();
                assertTrue(bounded.evidence(boundedRow, searched).searched());
                assertFalse(bounded.evidence(boundedRow, searched).forced());
                assertEquals(policy.allowForcedExtraction, bounded.evidence(boundedRow, forced).forced());
                assertEquals(1, boundedQueue.size());
                if (PeakEvidenceResult.enabled()) {
                    var output=(PeakEvidenceResult)boundedQueue.remove();
                    assertEquals(1,output.size());
                    assertNotNull(output.require(output.getGoodMSMSCandidates().get(0)));
                    assertEquals(policy.allowForcedExtraction,output.admitted().stream().anyMatch(c -> output.require(c).fallback()));
                    for (var c : output.admitted()) {
                        var evidence=output.require(c);
                        assertFalse(evidence.support().toTSV("fixture", c.getLibraryEntry().isDecoy()).isEmpty());
                        assertEquals(forced.getPeptideModSeq().equals(c.getLibraryEntry().getPeptideModSeq()) && forced.isDecoy()==c.getLibraryEntry().isDecoy(),evidence.fallback());
                    }
                }
            }

        }
    }

    @Test public void fullGradientReusesProcessingRangeWithoutReloadingOverlappingWindows() {
        String key = "context.study.assay.arm";
        String old = System.setProperty(key, "RT3");
        try {
            checkFullGradientProcessingRange();
        } finally { restore(key,old); }
    }

    private void checkFullGradientProcessingRange() {
        var p = SearchParameterParser.getDefaultParametersObject();
        var aa = p.getAAConstants();
        double mass = PeptideUtils.getPeptideModel("PEPTIDEK", aa)
                .getPrimaryIonObjects(p.getFragType(), (byte) 2, true)[3].getMass();
        var target = new LibraryEntry("synthetic", new HashSet<>(), 500, (byte) 2, "PEPTIDEK", 1,
                101, 1, new double[] {mass}, new float[] {1}, Optional.empty(), aa);
        var scans = new ArrayList<FragmentScan>();
        for (int i = 0; i < 3; i++) scans.add(new FragmentScan("synthetic", "scan" + i, i, 500,
                100 + i, 1, null, 499, 501, new double[0], new float[0], new float[0], (byte) 2, 100, 2000));
        var raw = (StripeFileInterface) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {StripeFileInterface.class}, (proxy, method, args) -> {
                    throw new AssertionError("Search task must reuse supplied scans/precursors: " + method.getName());
                });
        var tracker = new AssayCandidateTracker(List.of(new IsolationWindow("PEPTIDEK", 500,
                (byte) 2, 200, 202, false)), p);
        var factory = new ContextEncyclopediaScoringFactory(p, null, tracker, raw);
        var queue = new LinkedBlockingQueue<AbstractScoringResult>();
        factory.getScoringTask(factory.getLibraryScorer(null), new ArrayList<>(List.of(target, target.getDecoy(p))),
                scans, new Range(499, 501), 1, new PrecursorScanMap(new ArrayList<>()), queue).call();
        assertEquals(1, queue.size());
        assertEquals("DETECTED", tracker.detection(tracker.rows().get(0), null, 3).status());
    }
}
