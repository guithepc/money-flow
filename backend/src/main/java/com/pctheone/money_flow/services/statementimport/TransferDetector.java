package com.pctheone.money_flow.services.statementimport;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

//---- Money moving between the user's own accounts is not spending: a top-up, an exchange, paying the card bill,
//---- moving to savings or a transfer to someone with the user's own name. Detected lines start skipped; the user
//---- can still import them.
public final class TransferDetector {

    private static final List<String> MARKERS = List.of(
            "TRANSFERENCIA ENTRE CONTAS", "TRANSF ENTRE CONTAS", "ENTRE CONTAS PROPRIAS", "CONTA PROPRIA",
            "TOP UP", "TOP-UP", "TOPUP", "CARREGAMENTO", "EXCHANGED TO", "EXCHANGE TO", "CAMBIO",
            "PAGAMENTO DE FATURA", "PAGAMENTO FATURA", "PAG FATURA", "PAGAMENTO RECEBIDO",
            "APLICACAO RDB", "RESGATE RDB", "APLICACAO", "RESGATE", "CAIXINHA", "POUPANCA", "SAVINGS VAULT", "TO POCKET", "FROM POCKET");

    private static final Set<String> REVOLUT_TYPES = Set.of("TOPUP", "EXCHANGE", "CARREGAMENTO", "CAMBIO");

    private TransferDetector() {}

    public static boolean isOwnTransfer(String description, String bankType, String ownerName) {
        if (bankType != null && REVOLUT_TYPES.contains(plain(bankType)))
            return true;
        String text = plain(description);
        for (String marker : MARKERS)
            if (text.contains(marker))
                return true;
        return carriesOwnerName(text, ownerName);
    }

    //---- First and last name of the owner both present ("PIX ENVIADO GUILHERME PESSOA"): a transfer to themself.
    private static boolean carriesOwnerName(String text, String ownerName) {
        String[] names = Arrays.stream(plain(ownerName).split(" ")).filter(n -> n.length() >= 3).toArray(String[]::new);
        if (names.length < 2)
            return false;
        Set<String> words = new java.util.HashSet<>(Arrays.asList(text.split(" ")));
        return words.contains(names[0]) && words.contains(names[names.length - 1]);
    }

    private static String plain(String s) {
        if (s == null)
            return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9 -]+", " ").replaceAll("\\s+", " ").trim();
    }
}
