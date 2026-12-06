package com.pctheone.money_flow.services.statementimport;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

//---- Bank text -> merchant key: what the same shop looks like every month, without dates, terminal codes or card
//---- numbers. "COMPRA CARTAO 1234 12/03 PINGO DOCE LISBOA 0042" -> "PINGO DOCE LISBOA". Learned rules and history
//---- match on this key.
public final class DescriptionNormalizer {

    private static final Pattern DATE = Pattern.compile("\\b\\d{1,4}[/.-]\\d{1,2}([/.-]\\d{1,4})?\\b");
    private static final Pattern TIME = Pattern.compile("\\b\\d{1,2}:\\d{2}(:\\d{2})?\\b");
    private static final Pattern CARD_MASK = Pattern.compile("[*X]{2,}\\s*\\d+");
    private static final Pattern NON_WORD = Pattern.compile("[^A-Z0-9 ]+");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    //---- Noise prefixes, longest first so "COMPRA CARTAO" wins over "COMPRA".
    private static final List<String> PREFIXES = List.of(
            "COMPRA NO DEBITO", "COMPRA NO CREDITO", "COMPRA CARTAO DEBITO", "COMPRA CARTAO CREDITO", "COMPRA COM CARTAO",
            "COMPRA C CARTAO", "COMPRA CARTAO", "COMPRA DEBITO", "COMPRA ELO", "COMPRA VISA", "COMPRA MAESTRO", "COMPRA INTERNACIONAL",
            "CARD PAYMENT TO", "CARD PAYMENT", "PAGAMENTO CARTAO", "PAG CARTAO", "COMPRA", "DEBITO", "POS", "TPA", "PGTO");

    //---- Words that carry no merchant identity.
    private static final Set<String> STOP_TOKENS = Set.of("LDA", "SA", "LTDA", "ME", "EIRELI", "UNIPESSOAL", "BR", "PT");

    private DescriptionNormalizer() {}

    public static String normalize(String raw) {
        if (raw == null)
            return "";
        String s = Normalizer.normalize(raw, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toUpperCase(Locale.ROOT);
        s = CARD_MASK.matcher(s).replaceAll(" ");
        s = DATE.matcher(s).replaceAll(" ");
        s = TIME.matcher(s).replaceAll(" ");
        s = NON_WORD.matcher(s).replaceAll(" ");
        s = SPACES.matcher(s).replaceAll(" ").trim();
        //---- Tokens with digits are terminal ids, references or amounts; short ones ("MB WAY 2") may be meaningful.
        s = Arrays.stream(s.split(" "))
                .filter(t -> !t.isEmpty())
                .filter(t -> !(t.chars().anyMatch(Character::isDigit) && (t.length() >= 3 || t.chars().allMatch(Character::isDigit))))
                .filter(t -> !STOP_TOKENS.contains(t))
                .collect(Collectors.joining(" "));
        for (String prefix : PREFIXES) {
            if (s.equals(prefix))
                break;
            if (s.startsWith(prefix + " ")) {
                s = s.substring(prefix.length() + 1);
                break;
            }
        }
        s = s.length() > 120 ? s.substring(0, 120).trim() : s;
        return s.isEmpty() ? Normalizer.normalize(raw, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toUpperCase(Locale.ROOT).trim() : s;
    }

    //---- Share of words two keys have in common (Jaccard). Used to tell a duplicate from a coincidence.
    public static double similarity(String a, String b) {
        Set<String> left = new java.util.HashSet<>(Arrays.asList(normalize(a).split(" ")));
        Set<String> right = new java.util.HashSet<>(Arrays.asList(normalize(b).split(" ")));
        long common = left.stream().filter(right::contains).count();
        long union = left.size() + right.size() - common;
        return union == 0 ? 0 : (double) common / union;
    }
}
