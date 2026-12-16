package com.jobradar.tailoring.infra.pdf;

import java.io.IOException;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.Map;
import org.apache.pdfbox.pdmodel.font.PDFont;

/**
 * Makes text printable with the standard 14 fonts, which only cover WinAnsi (Latin-1 plus a few
 * typographic marks). PDFBox throws on anything else, which would fail a whole CV over one arrow.
 *
 * <p>Each character the font cannot encode is replaced, in order of preference, by a common ASCII
 * equivalent ("→" becomes "->"), by its base letter without accents ("ő" becomes "o"), or by "?".
 * Replacing a glyph never changes what a bullet claims; it only changes how one character looks.
 * Scripts outside Latin (Arabic, CJK) come out as "?", so a profile written in them needs Typst.
 */
final class WinAnsiText {

    private static final Map<Integer, String> EQUIVALENTS = Map.ofEntries(
            Map.entry(0x2192, "->"), Map.entry(0x2190, "<-"), Map.entry(0x2194, "<->"), Map.entry(0x21D2, "=>"),
            Map.entry(0x2265, ">="), Map.entry(0x2264, "<="), Map.entry(0x2260, "!="), Map.entry(0x2248, "~"),
            Map.entry(0x2212, "-"), Map.entry(0x2010, "-"), Map.entry(0x2011, "-"), Map.entry(0x2043, "-"),
            Map.entry(0x2713, "v"), Map.entry(0x2714, "v"), Map.entry(0x2715, "x"), Map.entry(0x2717, "x"),
            Map.entry(0x25CF, "•"), Map.entry(0x25AA, "•"), Map.entry(0x2023, "•"),
                        Map.entry(0x200B, ""), Map.entry(0x200C, ""), Map.entry(0x200D, ""), Map.entry(0xFEFF, ""),
            Map.entry(0x2032, "'"), Map.entry(0x2033, "\""), Map.entry(0x00AD, ""),
            // Letters with a stroke have no decomposition, so NFKD cannot strip them.
            Map.entry(0x0141, "L"), Map.entry(0x0142, "l"), Map.entry(0x0110, "D"), Map.entry(0x0111, "d"),
            Map.entry(0x0131, "i"), Map.entry(0x0126, "H"), Map.entry(0x0127, "h"));

    private final PDFont font;
    private final Map<Integer, String> cache = new HashMap<>();

    WinAnsiText(PDFont font) {
        this.font = font;
    }

    /** The text with every character the font cannot show replaced; tabs and newlines become spaces. */
    String sanitize(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        text.codePoints().forEach(cp -> out.append(cache.computeIfAbsent(cp, this::replacement)));
        return out.toString();
    }

    private String replacement(int codePoint) {
        // Every kind of space, the no-break ones included, becomes a plain space so the line
        // wrapper can break there and widths stay predictable.
        if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)
                || Character.isISOControl(codePoint)) {
            return " ";
        }
        String original = new String(Character.toChars(codePoint));
        if (encodable(original)) {
            return original;
        }
        String equivalent = EQUIVALENTS.get(codePoint);
        if (equivalent != null) {
            return equivalent;
        }
        String base = Normalizer.normalize(original, Normalizer.Form.NFKD).replaceAll("\\p{M}+", "");
        if (!base.isEmpty() && !base.equals(original) && base.codePoints().allMatch(c -> encodable(
                new String(Character.toChars(c))))) {
            return base;
        }
        return "?";
    }

    private boolean encodable(String character) {
        try {
            font.encode(character);
            return true;
        } catch (IllegalArgumentException | IOException e) {
            return false;
        }
    }
}
