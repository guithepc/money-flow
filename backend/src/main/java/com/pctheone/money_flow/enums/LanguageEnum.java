package com.pctheone.money_flow.enums;

//---- Owner language, stored lowercase in owner.language ("pt" / "en").
public enum LanguageEnum {
    PT("pt"),
    EN("en");

    private final String code;

    LanguageEnum(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    //---- Returns null for an unknown/empty code.
    public static LanguageEnum fromCode(String code) {
        for (LanguageEnum language : values())
            if (language.code.equalsIgnoreCase(code))
                return language;
        return null;
    }

}
