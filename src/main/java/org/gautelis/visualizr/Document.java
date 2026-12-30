package org.gautelis.visualizr;

import org.dcm4che3.data.*;
import org.dcm4che3.io.DicomInputStream;
import org.gautelis.dicom.model.*;
import org.gautelis.dicom.xpath.XPath;
import java.io.*;
import java.util.*;

final class Document {
    record Field(String id, String tag, String name, String vr, String value) {}
    record Node(String id, String tag, String name, int item, List<Field> fields, List<Node> children) {}
    record View(String name, String type, Node root) {}

    private final Map<Object,String> ids = new IdentityHashMap<>();
    private final DicomElement root;
    final View view;

    Document(String name, Attributes data) {
        root = new DicomElement("Dataset", data);
        view = new View(name, root.getDescription(), project(root, 0));
    }

    static Document read(String name, InputStream input) throws IOException {
        try (var stream = new DicomInputStream(input)) {
            // Exclude bulk payloads before constructing the XPath model.
            stream.setIncludeBulkData(DicomInputStream.IncludeBulkData.NO);
            Attributes data = stream.readDataset();
            if (data.isEmpty()) throw new IOException("Empty dataset");
            return new Document(name, data);
        }
    }

    private String register(Object object) {
        String id = "n" + ids.size();
        ids.put(object, id);
        return id;
    }

    private Node project(DicomElement element, int item) {
        String id = register(element);
        var fields = new ArrayList<Field>();
        for (var field : element.getDicomElements()) {
            String value = Objects.toString(field.getValue(), "");
            if (value.length() > 4096) value = value.substring(0, 4096) + "…";
            fields.add(new Field(register(field), field.getId(), field.getName(),
                    field.getVR().name(), value));
        }
        var children = new ArrayList<Node>();
        var counts = new HashMap<String,Integer>();
        for (var child : element.getChildren()) {
            children.add(project(child, counts.merge(child.getId(), 1, Integer::sum)));
        }
        return new Node(id, element.getId(), element.getName(), item, fields, children);
    }

    List<String> query(String expression) throws Exception {
        List<?> selected = new XPath(expression).selectNodes(root);
        return selected.stream().map(match -> {
            String id = ids.get(match);
            if (id == null) throw new IllegalArgumentException("Expected node selection");
            return id;
        }).toList();
    }

    static Document example() {
        var ds = new Attributes();
        ds.setString(Tag.SOPClassUID, VR.UI, UID.BasicTextSRStorage);
        ds.setString(Tag.PatientName, VR.PN, "Example^Synthetic");
        ds.setString(Tag.Modality, VR.CS, "SR");
        ds.setString(Tag.ValueType, VR.CS, "CONTAINER");
        var items = ds.newSequence(Tag.ContentSequence, 2);
        for (String side : List.of("Right", "Left")) {
            var entry = new Attributes();
            items.add(entry);
            entry.setString(Tag.RelationshipType, VR.CS, "CONTAINS");
            entry.setString(Tag.ValueType, VR.CS, "CODE");
            code(entry, Tag.ConceptNameCodeSequence, side.substring(0,1), side + " breast");
            code(entry, Tag.ConceptCodeSequence, "DENSITY", "Scattered densities");
        }
        return new Document("Example report · synthetic", ds);
    }

    private static void code(Attributes parent, int tag, String value, String meaning) {
        var code = new Attributes();
        parent.newSequence(tag, 1).add(code);
        code.setString(Tag.CodeValue, VR.SH, value);
        code.setString(Tag.CodingSchemeDesignator, VR.SH, "99DEMO");
        code.setString(Tag.CodeMeaning, VR.LO, meaning);
    }
}
