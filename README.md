# DICOM Visualizr

Explore a DICOM dataset and develop XPath expressions against its structure. This is a structure inspector, not a medical image viewer. A Java process runs the dicom-tools XPath navigator on the local machine. Svelte 5 renders the tree with D3 hierarchy and SVG. All frontend assets ship in the executable JAR.

## Run

Use Java 21 or newer. With no file, Visualizr starts with a synthetic two-sided mammography example. The example demonstrates relationships and is not a validated clinical SR.

```sh
java -jar target/dicom-visualizr.jar
java -jar target/dicom-visualizr.jar --no-browser /path/to/report.dcm
```

Open the URL from the terminal if the default browser does not open. Stop with Ctrl+C. One process holds one active dataset, shared across its tabs. Use a separate process for another independent session. The URL fragment contains a session token. Keep the launch URL private.

**Open file** reads one dataset. **Folder** selects a folder with a DICOMDIR at its root. Select a directory record and use **Open referenced file** on ReferencedFileID. The browser sends the chosen file to the loopback server and retains the folder list for resolving references. Use **DICOMDIR** to return. Directory records appear in sequence order. Opening DICOMDIR alone does not grant access to neighbouring files.

Drag the background to pan, scroll to zoom, and use + or − on a card to expand or collapse. Fit recentres the visible tree. Print uses the current viewport. Search scans keywords, tag strings and displayed values, including collapsed items.

## Build a query from an example

1. In the example, select **ConceptCodeSequence** below the first ContentSequence. In the inspector click **Start XPath here**. Run the initial expression to find both candidate items.
2. Select its sibling **ConceptNameCodeSequence** showing Right breast. Click **+ Condition** under CodeValue (R) and CodingSchemeDesignator (99DEMO). Purple lines trace your choices to the blue target.
3. Run the generated expression. The two conditions must hold on the same ConceptNameCodeSequence item. The result is the ConceptCodeSequence under the right side. The scheme alone matches both sides.
4. Select another attribute to add a constraint, or click a condition chip to remove it. Counts labelled “alone” measure each condition independently against the original target keyword. They are not cumulative.
5. Edit the expression freely. **Restore generated XPath** returns to the builder version. **Detach** keeps the expression and removes the builder. Use the result arrows to expand and centre each match. Gold identifies results, while purple marks the original examples, not evidence inferred from arbitrary hand-written XPath.

```xpath
//ConceptCodeSequence[
  ../ConceptNameCodeSequence[@CodeValue='R' and @CodingSchemeDesignator='99DEMO']
]
```

Append `/@CodeMeaning` to return attributes. The navigator models each sequence item as an element named after its sequence and scalar fields as XPath attributes. Generated queries generalise across repeated items without positional indexes. Independent predicates do not require distinct matching items. Check result counts on other reports. Hand-written expressions should select nodes, not scalar functions. Query bodies are limited to 8192 UTF-8 bytes.

## Standalone export

```sh
java -jar target/dicom-visualizr.jar report.dcm --html report.html
```

The output must be a new file. Open it directly in a browser to explore, search and construct an XPath. Evaluating XPath requires the running JAR. The file embeds displayed metadata, including possible patient identifiers, in reversible Base64. Treat it as sensitive. The reader excludes bulk data and uses the dicom-tools logical model. Values are previews capped at 4096 characters. This view does not preserve the full physical encoding, file meta header or pixel payload.

## Build from source

Install Java 21+, Maven, Node 22.13+ and npm. Install the sibling [dicom-tools](https://github.com/FrodeRanders/dicom-tools) 1.0-SNAPSHOT and its vopn prerequisite in your Maven repository first.

```sh
mvn -f ../dicom-tools/pom.xml install
mvn clean package
```

Maven runs npm ci, Svelte diagnostics, Node tests, Vite, JUnit and shading. The server integration test needs permission to bind a loopback socket. For frontend-only development use `cd frontend && npm ci && npm run build`. Vite emits to target/web. Runtime needs no JavaFX or Node installation.
