package org.gautelis.visualizr;

import org.junit.jupiter.api.Test;
import org.dcm4che3.data.*;
import org.dcm4che3.io.DicomOutputStream;
import java.io.*;
import java.net.http.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class DocumentTest {
    @Test void identities() throws Exception {
        var doc = Document.example();
        var children = doc.view.root().children();
        assertEquals(2, children.size());
        assertEquals(2, children.get(1).item());
        assertEquals(children.stream().map(Document.Node::id).toList(), doc.query("//ContentSequence"));
        var code = children.getFirst().children().getFirst();
        assertEquals(List.of(code.id()), doc.query("//ConceptNameCodeSequence[@CodeValue='R']"));
        assertEquals(code.fields().getFirst().id(), doc.query("//ConceptNameCodeSequence/@CodeValue").getFirst());
        assertTrue(doc.query("//Unknown").isEmpty());
        assertThrows(Exception.class, () -> doc.query("//["));
    }

    private byte[] fixture() throws Exception {
        var data = new Attributes();
        data.setString(Tag.SOPClassUID, VR.UI, UID.CTImageStorage);
        data.setString(Tag.SOPInstanceUID, VR.UI, "2.25.12345");
        data.setString(Tag.Modality, VR.CS, "CT");
        data.setBytes(Tag.PixelData, VR.OB, new byte[2048]);
        var buffer = new ByteArrayOutputStream();
        try (var stream = new DicomOutputStream(buffer, UID.ExplicitVRLittleEndian)) {
            stream.writeDataset(data.createFileMetaInformation(UID.ExplicitVRLittleEndian), data);
        }
        return buffer.toByteArray();
    }

    @Test void readAndExport() throws Exception {
        var doc = Document.read("test", new ByteArrayInputStream(fixture()));
        assertTrue(doc.view.root().fields().stream().anyMatch(f -> f.name().equals("Modality")));
        assertFalse(doc.view.root().fields().stream().anyMatch(f -> f.name().equals("PixelData")));
        assertTrue(Application.snapshot(doc).contains("id=\"snapshot\""));
    }

    @Test void relativePredicates() throws Exception {
        var doc = Document.example();
        String path = "//ConceptCodeSequence[../ConceptNameCodeSequence[@CodeValue='R' and @CodingSchemeDesignator='99DEMO'] and @CodeValue='DENSITY']";
        assertEquals(List.of(doc.view.root().children().getFirst().children().get(1).id()), doc.query(path));
        assertTrue(doc.query(path.replace("99DEMO","OTHER")).isEmpty());
    }

    @Test void server() throws Exception {
        var app = new Application(Document.example());
        var url = app.start();
        try {
            var client = HttpClient.newHttpClient();
            var response = HttpResponse.BodyHandlers.ofString();
            var get = HttpRequest.newBuilder(url.resolve("/api/document"));
            assertEquals(403, client.send(get.build(), response).statusCode());
            String auth = "Bearer " + url.getFragment();
            get.header("Authorization", auth);
            assertTrue(client.send(get.build(), response).body().contains("Synthetic"));
            var open = HttpRequest.newBuilder(url.resolve("/api/open")).header("Authorization", auth)
                    .header("X-File-Name", "test.dcm");
            var loaded = client.send(open.POST(HttpRequest.BodyPublishers.ofByteArray(fixture())).build(), response);
            assertEquals(200, loaded.statusCode());
            assertTrue(loaded.body().contains("Modality"));
            assertFalse(loaded.body().contains("PixelData"));
            assertEquals(400, client.send(open.POST(HttpRequest.BodyPublishers.ofString("bad")).build(), response).statusCode());
            assertEquals(loaded.body(), client.send(get.build(), response).body());
        } finally { app.stop(); }
    }
}
