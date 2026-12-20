package org.searlelab.context.xic;

import static org.junit.Assert.*;
import java.nio.file.Files;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.searlelab.context.datastructures.IsolationWindow;
import edu.washington.gs.maccoss.encyclopedia.datastructures.LibraryPrecursorMetadata;
import edu.washington.gs.maccoss.encyclopedia.filereaders.SearchParameterParser;

public class AssayReferenceResolverTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    @Test public void absentLibraryAndFastaIsAnErrorForTargetsAndEntrapments() throws Exception {
        var p = SearchParameterParser.getDefaultParametersObject();
        var fasta = temp.newFile("proteins.fasta");
        Files.writeString(fasta.toPath(), ">protein\nMABCDEFGK\n");
        var identities = new AssayIdentityResolver(List.of(), p.getAAConstants());
        for (boolean entrapment : new boolean[] {false, true}) {
            var assay = new IsolationWindow("PEPTIDEK", 500, (byte) 2, 100, 102, entrapment);
            var error = assertThrows(java.io.IOException.class, () -> AssayReferenceResolver.missingMetadata(
                    List.of(assay), List.of(), identities, fasta, p));
            assertTrue(error.getMessage().contains("Assay row 1 (PEPTIDEK, charge 2)"));
            assertTrue(error.getMessage().contains("absent from both"));
        }
    }
    @Test public void shuffledEntrapmentsGetAPlaceholderOnlyWhenAllowed() throws Exception {
        var p = SearchParameterParser.getDefaultParametersObject();
        var fasta = temp.newFile("proteins.fasta");
        Files.writeString(fasta.toPath(), ">protein\nMPEPTIDEKAREALTRAPK\n");
        var source = List.of(new LibraryPrecursorMetadata("LIBRARYK", (byte) 2, List.of("source")));
        var identities = new AssayIdentityResolver(source, p.getAAConstants());
        var shuffled = new IsolationWindow("KEDITPEP", 500, (byte) 2, 100, 102, true);
        var fastaTrap = new IsolationWindow("REALTRAPK", 520, (byte) 2, 100, 102, true);
        var libraryRow = new IsolationWindow("LIBRARYK", 510, (byte) 2, 100, 102, true);
        var target = new IsolationWindow("NOTHERE", 530, (byte) 2, 100, 102, false);

        var allowed = AssayReferenceResolver.missingMetadata(List.of(libraryRow, shuffled, fastaTrap), source,
                identities, fasta, p, true);
        assertEquals(2, allowed.size());
        assertEquals(List.of(AssayReferenceResolver.ENTRAPMENT_ACCESSION), allowed.get(0).getAccessions());
        assertEquals(List.of("protein"), allowed.get(1).getAccessions());

        assertThrows(java.io.IOException.class, () -> AssayReferenceResolver.missingMetadata(
                List.of(shuffled), source, identities, fasta, p, false));
        assertThrows(java.io.IOException.class, () -> AssayReferenceResolver.missingMetadata(
                List.of(target), source, identities, fasta, p, true));
    }
    @Test public void resolvesRealFastaAccessionsAndPreservesChargeIdentity() throws Exception {
        var p = SearchParameterParser.getDefaultParametersObject();
        var fasta = temp.newFile("proteins.fasta");
        Files.writeString(fasta.toPath(), ">first\nMPEPTIDEKA\n>second\nAPEPTIDEKM\n");
        var source = List.of(new LibraryPrecursorMetadata("PEPTIDEK", (byte) 2, List.of("source")));
        var identities = new AssayIdentityResolver(source, p.getAAConstants());
        var assay = new IsolationWindow("PEPTIDEK", 500, (byte) 3, 100, 102, false);
        var result = AssayReferenceResolver.missingMetadata(List.of(assay, assay), source, identities, fasta, p);
        assertEquals(1, result.size());
        assertEquals(3, result.get(0).getPrecursorCharge());
        assertEquals(List.of("first", "second"), result.get(0).getAccessions());
        assertTrue(AssayReferenceResolver.missingMetadata(List.of(new IsolationWindow("PEPTIDEK", 500,
                (byte) 2, 100, 102, false)), source, identities, temp.getRoot(), p).isEmpty());
    }
}
