package com.opengym.finance;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Genera exportables simples (CSV y PDF basico) de los reportes de la sede (HU-23). */
final class ReportExporter {

    private ReportExporter() {
    }

    static byte[] csv(List<String> headers, List<List<String>> rows) {
        StringBuilder out = new StringBuilder("\uFEFF");
        appendCsvRow(out, headers);
        for (List<String> row : rows) {
            appendCsvRow(out, row);
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void appendCsvRow(StringBuilder out, List<String> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            String value = cells.get(i) == null ? "" : cells.get(i);
            if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
                out.append('"').append(value.replace("\"", "\"\"")).append('"');
            } else {
                out.append(value);
            }
        }
        out.append("\r\n");
    }

    /**
     * PDF minimo sin dependencias externas: paginas A4 con texto Helvetica y corte de linea
     * automatico. Suficiente para listados e informes imprimibles.
     */
    static byte[] pdf(String title, String subtitle, List<String> headers, List<List<String>> rows) {
        List<String> lines = new ArrayList<>();
        lines.add(title);
        if (subtitle != null && !subtitle.isBlank()) {
            lines.add(subtitle);
        }
        lines.add("");
        if (headers != null && !headers.isEmpty()) {
            lines.add(String.join(" | ", headers.stream().map(ReportExporter::ascii).toList()));
            lines.add("-".repeat(Math.min(110, 16 * headers.size())));
        }
        if (rows != null) {
            for (List<String> row : rows) {
                String line = String.join(" | ", row.stream()
                        .map(value -> value == null ? "" : ascii(value)).toList());
                while (line.length() > 110) {
                    lines.add(line.substring(0, 110));
                    line = "  " + line.substring(110);
                }
                lines.add(line);
            }
        }
        if (rows == null || rows.isEmpty()) {
            lines.add("(sin datos)");
        }

        int linesPerPage = 52;
        List<List<String>> pages = new ArrayList<>();
        for (int i = 0; i < lines.size(); i += linesPerPage) {
            pages.add(lines.subList(i, Math.min(lines.size(), i + linesPerPage)));
        }
        if (pages.isEmpty()) {
            pages.add(List.of(title));
        }

        List<String> objects = new ArrayList<>();
        // 1 catalogo, 2 pages, 3 font, luego paginas pares y contenidos.
        objects.add("<< /Type /Catalog /Pages 2 0 R >>");
        objects.add("<< /Type /Pages /Kids [] /Count 0 >>");
        objects.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>");

        List<Integer> pageIds = new ArrayList<>();
        for (List<String> pageLines : pages) {
            StringBuilder content = new StringBuilder();
            content.append("BT\n/F1 10 Tf\n40 800 Td\n14 TL\n");
            for (String line : pageLines) {
                content.append('(').append(escapePdf(line)).append(") Tj T*\n");
            }
            content.append("ET\n");
            String stream = content.toString();
            int contentId = objects.size() + 1;
            objects.add("<< /Length " + stream.getBytes(StandardCharsets.US_ASCII).length + " >>\nstream\n"
                    + stream + "endstream");
            int pageId = objects.size() + 1;
            objects.add("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842]"
                    + " /Resources << /Font << /F1 3 0 R >> >> /Contents " + contentId + " 0 R >>");
            pageIds.add(pageId);
        }
        String kids = String.join(" ", pageIds.stream().map(id -> id + " 0 R").toList());
        objects.set(1, "<< /Type /Pages /Kids [" + kids + "] /Count " + pageIds.size() + " >>");

        StringBuilder pdf = new StringBuilder("%PDF-1.4\n");
        List<Integer> offsets = new ArrayList<>();
        for (int i = 0; i < objects.size(); i++) {
            offsets.add(pdf.length());
            pdf.append(i + 1).append(" 0 obj\n").append(objects.get(i)).append("\nendobj\n");
        }
        int xrefOffset = pdf.length();
        pdf.append("xref\n0 ").append(objects.size() + 1).append("\n");
        pdf.append("0000000000 65535 f \n");
        for (int offset : offsets) {
            pdf.append(String.format(Locale.ROOT, "%010d 00000 n \n", offset));
        }
        pdf.append("trailer\n<< /Size ").append(objects.size() + 1).append(" /Root 1 0 R >>\n");
        pdf.append("startxref\n").append(xrefOffset).append("\n%%EOF\n");
        return pdf.toString().getBytes(StandardCharsets.US_ASCII);
    }

    private static String ascii(String value) {
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
        StringBuilder out = new StringBuilder(normalized.length());
        for (char c : normalized.toCharArray()) {
            out.append(c >= 32 && c <= 126 ? c : '?');
        }
        return out.toString();
    }

    private static String escapePdf(String value) {
        return ascii(value).replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)");
    }
}
