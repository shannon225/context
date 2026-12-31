package org.searlelab.context.encyclopedia;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.GZIPOutputStream;
import org.searlelab.msrawjava.io.StripeFileInterface;
import edu.washington.gs.maccoss.encyclopedia.algorithms.*;
import edu.washington.gs.maccoss.encyclopedia.algorithms.library.PeptideCentricSupportEvidence;
import edu.washington.gs.maccoss.encyclopedia.algorithms.percolator.PercolatorPeptide;

/** Called on the single feature writer thread. Keep its order even for repeated base IDs. */
public final class PeakEvidenceWriter implements AutoCloseable {
    private final BufferedWriter ledger, traces;
    private int serial, winners;
    private Exception failure;
    private static BufferedWriter open(File file, String suffix) throws IOException {
        return new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(
                Path.of(file + suffix), StandardOpenOption.CREATE_NEW)), StandardCharsets.UTF_8));
    }
    public PeakEvidenceWriter(File file) throws IOException {
        ledger=open(file,".peaks.tsv.gz");
        try { traces=open(file,".traces.tsv.gz"); }
        catch (IOException e) { ledger.close(); throw e; }
        ledger.write("candidate\tassay_row\twinner_order\tsequence\tcharge\tfraction\twindow_start\twindow_stop\tscan\tapex_s\tpath\tprimary\t"
                +PeptideCentricSupportEvidence.header()+"\n");
        traces.write("candidate\tordinal\textracted_index\tion\tmz\tcorrelation\tarea\treconstructed_start_index\treconstructed_stop_index\treconstructed_start_s\treconstructed_stop_s\tscans\ttimes_s\textracted\tprocessed\tconsensus\n");
    }
    void record(AbstractScoringResult result, StripeFileInterface raw) {
        if (failure!=null || !result.hasScoredResults()) return;
        try {
            var peaks=(PeakEvidenceResult)result;
            var kept=peaks.getGoodMSMSCandidates();
            if (kept.size()!=1) throw new IllegalStateException("Expected one TDC winner");
            peaks.require(kept.get(0));
            for (var psm : peaks.admitted()) {
                var peak=peaks.require(psm);
                var entry=psm.getLibraryEntry();
                var scan=psm.getMSMS();
                String id=PercolatorPeptide.getPSMID(entry,scan.getScanStartTime(),raw);
                int order=psm==kept.get(0)?++winners:0;
                ledger.write(++serial+"\t"+peaks.row+"\t"+order+"\t"+entry.getPeptideModSeq()+"\t"
                        +entry.getPrecursorCharge()+"\t"+scan.getFraction()+"\t"+peak.isolation().getStart()+"\t"
                        +peak.isolation().getStop()+"\t"+scan.getSpectrumIndex()+"\t"+scan.getScanStartTime()+"\t"
                        +(peak.fallback()?"fallback":"ordinary")+"\t"+psm.getPrimaryScore()+"\t"
                        +peak.support().toTSV(id,entry.isDecoy())+"\n");
                for (String line : peak.traces().split("\n")) if (!line.isEmpty()) traces.write(serial+"\t"+line+"\n");
            }
        } catch (Exception e) { failure=e; } // drain the queue and fail the owning job on close
    }
    @Override public void close() throws IOException {
        try (ledger; traces) {
            if (failure!=null) throw new IOException("Peak evidence failed",failure);
            if (winners==0) throw new IOException("No peak evidence produced");
        }
    }
}
