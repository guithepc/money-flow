package com.pctheone.money_flow.services.email;

import com.pctheone.money_flow.enums.LanguageEnum;
import org.springframework.web.util.HtmlUtils;

//---- Texts of the password reset emails, in the owner's language (pt or en).
public final class PasswordResetEmails {

    private PasswordResetEmails() {
    }

    public static EmailMessage link(String to, String name, String link, int ttlMinutes, LanguageEnum language, String idempotencyKey) {
        boolean en = language == LanguageEnum.EN;
        String subject = en ? "Money Flow: reset your password" : "Money Flow: redefinir sua senha";
        String greeting = greeting(name, en);
        String intro = en
                ? "We got a request to reset your Money Flow password. The link below is valid for " + ttlMinutes + " minutes:"
                : "Recebemos um pedido para redefinir a sua senha do Money Flow. O link abaixo vale por " + ttlMinutes + " minutos:";
        String button = en ? "Reset password" : "Redefinir senha";
        String ignore = en
                ? "If you didn't ask for it, ignore this email: your password stays the same."
                : "Se não foi você que pediu, ignore este email: a sua senha continua a mesma.";

        String text = greeting + "\n\n" + intro + "\n" + link + "\n\n" + ignore + "\n";
        String html = page(
                "<p>" + esc(greeting) + "</p>"
                        + "<p>" + esc(intro) + "</p>"
                        + "<p><a href=\"" + esc(link) + "\" style=\"display:inline-block;padding:12px 20px;background:#111;color:#fff;"
                        + "text-decoration:none;border-radius:8px\">" + esc(button) + "</a></p>"
                        + "<p style=\"font-size:13px;color:#555\">" + esc(link) + "</p>"
                        + "<p style=\"font-size:13px;color:#555\">" + esc(ignore) + "</p>");
        return new EmailMessage(to, subject, text, html, idempotencyKey);
    }

    public static EmailMessage changed(String to, String name, String forgotUrl, String supportEmail, LanguageEnum language, String idempotencyKey) {
        boolean en = language == LanguageEnum.EN;
        String subject = en ? "Money Flow: your password was changed" : "Money Flow: sua senha foi alterada";
        String greeting = greeting(name, en);
        String body = en
                ? "Your Money Flow password was just changed, and every open session was ended."
                : "A sua senha do Money Flow acabou de ser alterada, e todas as sessões abertas foram encerradas.";
        String notYou = en
                ? "Wasn't you? Reset it again now at " + forgotUrl + " and write to " + supportEmail + "."
                : "Não foi você? Redefina de novo agora em " + forgotUrl + " e escreva para " + supportEmail + ".";

        String text = greeting + "\n\n" + body + "\n\n" + notYou + "\n";
        String html = page("<p>" + esc(greeting) + "</p><p>" + esc(body) + "</p><p>" + esc(notYou) + "</p>");
        return new EmailMessage(to, subject, text, html, idempotencyKey);
    }

    private static String greeting(String name, boolean en) {
        String first = name == null || name.isBlank() ? null : name.trim().split("\\s+")[0];
        if (en)
            return first == null ? "Hi," : "Hi " + first + ",";
        return first == null ? "Olá," : "Olá, " + first + ",";
    }

    private static String page(String content) {
        return "<!DOCTYPE html><html><body style=\"font-family:-apple-system,Segoe UI,Roboto,sans-serif;color:#111;"
                + "line-height:1.5;max-width:520px;margin:0 auto;padding:24px\">" + content + "</body></html>";
    }

    private static String esc(String value) {
        return HtmlUtils.htmlEscape(value, "UTF-8");
    }
}
