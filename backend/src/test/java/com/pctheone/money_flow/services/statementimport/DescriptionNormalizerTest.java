package com.pctheone.money_flow.services.statementimport;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class DescriptionNormalizerTest {

    @Test
    void stripsDatesCodesCardsAndPrefixes() {
        Assertions.assertEquals("PINGO DOCE LISBOA", DescriptionNormalizer.normalize("COMPRA CARTAO 1234 12/03 PINGO DOCE LISBOA 0042"));
        Assertions.assertEquals("PADARIA PAO", DescriptionNormalizer.normalize("Compra no débito - Padaria, Pão"));
        Assertions.assertEquals("MB WAY TRF JOAO S", DescriptionNormalizer.normalize("MB WAY TRF JOAO S 15:32"));
        Assertions.assertEquals("PAYPAL SPOTIFY", DescriptionNormalizer.normalize("PAYPAL *SPOTIFY ****4321"));
        Assertions.assertEquals("CONTINENTE", DescriptionNormalizer.normalize("Continente Lda"));
    }

    //---- The same shop on different days and terminals lands on the same key: that's what rules match on.
    @Test
    void sameShopSameKey() {
        Assertions.assertEquals(DescriptionNormalizer.normalize("COMPRA 4455 01/02 UBER TRIP 998877"),
                DescriptionNormalizer.normalize("COMPRA 4455 15/02 UBER TRIP 112233"));
    }

    @Test
    void similarityIgnoresNoise() {
        Assertions.assertTrue(DescriptionNormalizer.similarity("COMPRA 01/02 PINGO DOCE", "Pingo Doce") >= 0.99);
        Assertions.assertEquals(0, DescriptionNormalizer.similarity("mercado", "PINGO DOCE"));
    }

    @Test
    void ownTransfersAreDetected() {
        Assertions.assertTrue(TransferDetector.isOwnTransfer("Top-Up by *1234", null, "Ana Souza"));
        Assertions.assertTrue(TransferDetector.isOwnTransfer("Anything", "EXCHANGE", "Ana Souza"));
        Assertions.assertTrue(TransferDetector.isOwnTransfer("Pagamento de fatura", null, "Ana Souza"));
        Assertions.assertTrue(TransferDetector.isOwnTransfer("Transferência enviada pelo Pix - ANA MARIA SOUZA", null, "Ana Souza"));
        Assertions.assertFalse(TransferDetector.isOwnTransfer("Transferência enviada pelo Pix - JOAO SOUZA", null, "Ana Souza"));
        Assertions.assertFalse(TransferDetector.isOwnTransfer("PINGO DOCE", "CARD_PAYMENT", "Ana"));
    }
}
