package com.pctheone.money_flow.services.statementimport;

//---- The file is not a statement we can read. The message is safe to show and log: it never quotes the file's content.
//---- code lets the PWA show its own translated text.
public class StatementParseException extends RuntimeException {

    public enum Code { EMPTY, UNSUPPORTED, TOO_MANY_LINES, NOT_A_STATEMENT, UNREADABLE, CURRENCY_MISMATCH }

    private final Code code;

    public StatementParseException(String message) {
        this(Code.UNREADABLE, message);
    }

    public StatementParseException(Code code, String message) {
        super(message);
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
