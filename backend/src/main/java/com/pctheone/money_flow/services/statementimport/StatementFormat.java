package com.pctheone.money_flow.services.statementimport;

//---- Formats the importer reads. CSV ones are recognised by their header, OFX by its tags.
public enum StatementFormat {
    OFX,
    REVOLUT_CSV,
    NUBANK_ACCOUNT_CSV,
    NUBANK_CARD_CSV,
    //---- Read by the model (AiStatementReader): PDF statement, photo or screenshot.
    PDF,
    IMAGE
}
