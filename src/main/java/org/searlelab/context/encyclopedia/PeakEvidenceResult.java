package org.searlelab.context.encyclopedia;

import java.util.*;
import edu.washington.gs.maccoss.encyclopedia.algorithms.*;
import edu.washington.gs.maccoss.encyclopedia.algorithms.library.PeptideCentricSupportEvidence;
import edu.washington.gs.maccoss.encyclopedia.algorithms.quantitation.*;
import edu.washington.gs.maccoss.encyclopedia.datastructures.SearchParameters;
import edu.washington.gs.maccoss.encyclopedia.utils.massspec.FragmentIon;
import org.searlelab.msrawjava.model.FragmentScan;
import org.searlelab.msrawjava.model.Range;

/** Study-only attachment. TDC sorting and trimming are inherited unchanged. */
public final class PeakEvidenceResult extends TDCPeptideScoringResult {
    public static boolean enabled() { return Boolean.getBoolean("context.study.peakEvidence"); }
    public record Peak(PeptideCentricSupportEvidence support, Range isolation, boolean fallback, String traces) {}
    private final IdentityHashMap<ScoredPSM,Peak> peaks = new IdentityHashMap<>();
    private final List<ScoredPSM> admitted = new ArrayList<>();
    final int row;
    public PeakEvidenceResult(int row) { this.row = row; }

    public void attach(Peak peak) {
        var psm = getGoodMSMSCandidates().get(size()-1);
        if (peaks.put(psm, Objects.requireNonNull(peak)) != null) throw new IllegalStateException("Duplicate peak");
        admitted.add(psm);
    }

    public Peak require(ScoredPSM psm) {
        return Objects.requireNonNull(peaks.get(psm), "Candidate has no peak evidence");
    }
    List<ScoredPSM> admitted() { return Collections.unmodifiableList(admitted); }

    static int rawPositive(float[] intensities) {
        int count = 0;
        for (float intensity : intensities) if (intensity > 0) count++;
        return count;
    }

    static Peak capture(TransitionRefinementData data, float[] times, List<FragmentScan> scans,
            int index, int lower, float[][] extracted, float[][] processed, Range isolation,
            boolean fallback, boolean assay, FragmentIon[] ions, List<Integer> kept,
            ArrayList<float[]> curves, SearchParameters params) {
        int count = rawPositive(extracted[index]);
        float center = scans.get(index).getScanStartTime();
        var support = PeptideCentricSupportEvidence.from(data, times, center, count, processed, index);
        // Native refinement returns empty arrays for a forced candidate with no fragment signal.
        if (!assay || (kept.isEmpty() && data.getIntegrationArray().length==0)) return new Peak(support, isolation, fallback, "");
        if (kept.size()!=data.getIntegrationArray().length || (data.getMedianChromatogram().length!=0 && times.length!=data.getMedianChromatogram().length))
            throw new IllegalStateException("Fragment or consensus dimensions changed");
        // Repeat only the first median calculation on copies. Never replace the scorer's measurements.
        var copies = new ArrayList<float[]>();
        for (var curve : curves) copies.add(curve.clone());
        var span = TransitionRefiner.extractMedianChromatogram(center, copies, times.clone(), Optional.empty(),
                false, params.getMinNumIntegratedRTPoints(), params.getExpectedPeakWidth()).getIndices();
        int[] ids = new int[times.length];
        for (int i=0; i<ids.length; i++) ids[i]=scans.get(lower+i).getSpectrumIndex();
        var lines = new StringBuilder();
        for (int i=0; i<kept.size(); i++) {
            int j=kept.get(i);
            float[] curve=curves.get(i);
            if (curve.length!=times.length) throw new IllegalStateException("Bad trace length");
            var area=TransitionRefiner.integrate(span, times.clone(), curve.clone());
            if (Float.compare(area.getOne()-area.getTwo(),data.getIntegrationArray()[i])!=0)
                throw new IllegalStateException("Reconstructed area disagrees with scorer");
            float[] raw=new float[times.length];
            for (int k=0;k<raw.length;k++) raw[k]=extracted[lower+k][j];
            lines.append(i).append('\t').append(j).append('\t').append(ions[j].getName()).append('\t')
                .append(ions[j].getMass()).append('\t').append(data.getCorrelationArray()[i]).append('\t')
                .append(data.getIntegrationArray()[i]).append('\t').append(span.getStart()).append('\t')
                .append(span.getStop()).append('\t').append(times[span.getStart()]).append('\t')
                .append(times[span.getStop()]).append('\t').append(Arrays.toString(ids)).append('\t')
                .append(Arrays.toString(times)).append('\t').append(Arrays.toString(raw)).append('\t')
                .append(Arrays.toString(curve)).append('\t').append(Arrays.toString(data.getMedianChromatogram())).append('\n');
        }
        return new Peak(support,isolation,fallback,lines.toString());
    }
}
