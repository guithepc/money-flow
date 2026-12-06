package com.pctheone.money_flow.services.ai;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

//---- Guardrails P0, amount grounding: the numbers the owner actually said or typed ("gastei 40,50", "1.500",
//---- "2 mil", "quarenta e cinco reais", "two hundred"). The agent may only register an amount that is among them,
//---- so a misheard, invented or injected value never becomes a transaction on its own.
//---- Deliberately generous (every reading of "1.500" counts): it only has to tell "said" from "never said".
public final class SpokenAmounts {

    private SpokenAmounts() {}

    private static final Pattern DIGITS = Pattern.compile("\\d+(?:[.,]\\d+)*");

    private static final Map<String, Integer> UNITS = Map.ofEntries(
            Map.entry("zero", 0), Map.entry("um", 1), Map.entry("uma", 1), Map.entry("dois", 2), Map.entry("duas", 2),
            Map.entry("tres", 3), Map.entry("quatro", 4), Map.entry("cinco", 5), Map.entry("seis", 6), Map.entry("sete", 7),
            Map.entry("oito", 8), Map.entry("nove", 9), Map.entry("dez", 10), Map.entry("onze", 11), Map.entry("doze", 12),
            Map.entry("treze", 13), Map.entry("catorze", 14), Map.entry("quatorze", 14), Map.entry("quinze", 15),
            Map.entry("dezesseis", 16), Map.entry("dezasseis", 16), Map.entry("dezessete", 17), Map.entry("dezassete", 17),
            Map.entry("dezoito", 18), Map.entry("dezenove", 19), Map.entry("dezanove", 19),
            Map.entry("vinte", 20), Map.entry("trinta", 30), Map.entry("quarenta", 40), Map.entry("cinquenta", 50),
            Map.entry("sessenta", 60), Map.entry("setenta", 70), Map.entry("oitenta", 80), Map.entry("noventa", 90),
            Map.entry("cem", 100), Map.entry("cento", 100), Map.entry("duzentos", 200), Map.entry("duzentas", 200),
            Map.entry("trezentos", 300), Map.entry("trezentas", 300), Map.entry("quatrocentos", 400), Map.entry("quatrocentas", 400),
            Map.entry("quinhentos", 500), Map.entry("quinhentas", 500), Map.entry("seiscentos", 600), Map.entry("seiscentas", 600),
            Map.entry("setecentos", 700), Map.entry("setecentas", 700), Map.entry("oitocentos", 800), Map.entry("oitocentas", 800),
            Map.entry("novecentos", 900), Map.entry("novecentas", 900),
            Map.entry("one", 1), Map.entry("two", 2), Map.entry("three", 3), Map.entry("four", 4), Map.entry("five", 5),
            Map.entry("six", 6), Map.entry("seven", 7), Map.entry("eight", 8), Map.entry("nine", 9), Map.entry("ten", 10),
            Map.entry("eleven", 11), Map.entry("twelve", 12), Map.entry("thirteen", 13), Map.entry("fourteen", 14),
            Map.entry("fifteen", 15), Map.entry("sixteen", 16), Map.entry("seventeen", 17), Map.entry("eighteen", 18),
            Map.entry("nineteen", 19), Map.entry("twenty", 20), Map.entry("thirty", 30), Map.entry("forty", 40),
            Map.entry("fifty", 50), Map.entry("sixty", 60), Map.entry("seventy", 70), Map.entry("eighty", 80), Map.entry("ninety", 90));

    private static final Map<String, Long> MULTIPLIERS = Map.of(
            "mil", 1_000L, "k", 1_000L, "thousand", 1_000L,
            "milhao", 1_000_000L, "milhoes", 1_000_000L, "million", 1_000_000L, "millions", 1_000_000L);

    private static final Set<String> HUNDRED = Set.of("hundred");
    private static final Set<String> JOINERS = Set.of("e", "and");

    //---- Every number found in the text, in every plausible reading.
    public static Set<BigDecimal> extract(String text) {
        Set<BigDecimal> values = new HashSet<>();
        if (text == null || text.isBlank())
            return values;
        String folded = fold(text);
        digits(folded, values);
        words(folded, values);
        return values;
    }

    //---- The amount was said if it is among the numbers, or its whole part is ("45 reais e 90 centavos" = 45,90).
    public static boolean said(BigDecimal amount, List<String> texts) {
        if (amount == null)
            return false;
        BigDecimal whole = amount.setScale(0, RoundingMode.DOWN);
        for (String text : texts)
            for (BigDecimal value : extract(text))
                if (value.compareTo(amount) == 0 || value.compareTo(whole) == 0)
                    return true;
        return false;
    }

    private static void digits(String text, Set<BigDecimal> values) {
        Matcher matcher = DIGITS.matcher(text);
        while (matcher.find()) {
            Set<BigDecimal> readings = readings(matcher.group());
            String after = text.substring(matcher.end()).stripLeading();
            Long multiplier = null;
            for (Map.Entry<String, Long> entry : MULTIPLIERS.entrySet())
                if (after.startsWith(entry.getKey()) && (after.length() == entry.getKey().length() || !Character.isLetter(after.charAt(entry.getKey().length()))))
                    multiplier = entry.getValue();
            values.addAll(readings);
            if (multiplier != null)
                for (BigDecimal reading : readings)
                    values.add(reading.multiply(BigDecimal.valueOf(multiplier)));
        }
    }

    //---- "1.500" -> 1500 and 1.5; "25,90" -> 25.90; "1.234,56" -> 1234.56; "1,234.56" -> 1234.56.
    static Set<BigDecimal> readings(String token) {
        Set<BigDecimal> readings = new HashSet<>();
        readings.add(new BigDecimal(token.replace(".", "").replace(",", "")));
        int lastSeparator = Math.max(token.lastIndexOf('.'), token.lastIndexOf(','));
        if (lastSeparator > 0) {
            String whole = token.substring(0, lastSeparator).replace(".", "").replace(",", "");
            String fraction = token.substring(lastSeparator + 1);
            if (!whole.isEmpty() && !fraction.isEmpty())
                readings.add(new BigDecimal(whole + "." + fraction));
        }
        return readings;
    }

    //---- "quarenta e cinco" = 45, "dois mil e quinhentos" = 2500, "cinco e noventa" = 5 and 90 (a joiner before a
    //---- bigger or equal small number starts a new number), "two hundred fifty" = 250.
    private static void words(String text, Set<BigDecimal> values) {
        String[] tokens = text.split("[^a-z0-9]+");
        long total = 0, current = 0;
        long lastSmall = Long.MAX_VALUE;
        boolean inNumber = false;
        for (String token : tokens) {
            if (token.isEmpty())
                continue;
            Integer unit = UNITS.get(token);
            Long multiplier = MULTIPLIERS.get(token);
            if (unit != null) {
                if (inNumber && unit >= lastSmall) {
                    values.add(BigDecimal.valueOf(total + current));
                    total = 0;
                    current = 0;
                }
                current += unit;
                lastSmall = unit;
                inNumber = true;
            } else if (HUNDRED.contains(token) && inNumber) {
                current = (current == 0 ? 1 : current) * 100;
                lastSmall = 100;
            } else if (multiplier != null && !"k".equals(token)) {
                total += (current == 0 ? 1 : current) * multiplier;
                current = 0;
                lastSmall = Long.MAX_VALUE;
                inNumber = true;
            } else if (JOINERS.contains(token) && inNumber) {
                continue;
            } else if (inNumber) {
                values.add(BigDecimal.valueOf(total + current));
                total = 0;
                current = 0;
                lastSmall = Long.MAX_VALUE;
                inNumber = false;
            }
        }
        if (inNumber)
            values.add(BigDecimal.valueOf(total + current));
    }

    private static String fold(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }
}
