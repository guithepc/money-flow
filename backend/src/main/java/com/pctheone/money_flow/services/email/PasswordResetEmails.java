package com.pctheone.money_flow.services.email;

import com.pctheone.money_flow.enums.LanguageEnum;
import org.springframework.web.util.HtmlUtils;

import java.util.Locale;

//---- Password reset emails in the owner's language (pt or en). Layout "A · Papel" from Paper (page "E-mails —
//---- Redefinição de senha"): table-based with inline styles, the only markup Gmail and Outlook render reliably.
//---- Custom fonts load in Apple Mail and fall back to the system font elsewhere.
public final class PasswordResetEmails {

    private static final String PAPER = "#FBFAF6";
    private static final String INK = "#0B0E3A";
    private static final String LIME = "#E2FF2E";
    private static final String INDIGO = "#252A86";
    private static final String BACKDROP = "#EFEDE6";
    private static final String LINE = "#E2E1E3";
    private static final String MUTED = "#6D6F88";

    private static final String DISPLAY = "'Plus Jakarta Sans',-apple-system,'Segoe UI',Helvetica,Arial,sans-serif";
    private static final String BODY = "'Space Grotesk',-apple-system,'Segoe UI',Helvetica,Arial,sans-serif";
    private static final String MONO = "'Space Mono',ui-monospace,Menlo,Consolas,monospace";

    private PasswordResetEmails() {
    }

    public static EmailMessage link(String to, String name, String link, String frontendUrl, int ttlMinutes,
                                    LanguageEnum language, String idempotencyKey) {
        boolean en = language == LanguageEnum.EN;
        String first = firstName(name);
        String subject = en ? "Money Flow: reset your password" : "Money Flow: redefinir sua senha";
        String eyebrow = en ? "Reset password" : "Redefinir senha";
        String title = en
                ? (first == null ? "Let's set a new password." : "Let's set a new password, " + first + ".")
                : (first == null ? "Vamos criar uma senha nova." : "Vamos criar uma senha nova, " + first + ".");
        String body = en
                ? "We got a request to reset your account's password. Tap the button below to choose a new one. The link is valid for " + ttlMinutes + " minutes and works only once."
                : "Recebemos um pedido para redefinir a senha da sua conta. Toque no botão abaixo para escolher uma nova. O link vale por " + ttlMinutes + " minutos e só funciona uma vez.";
        String button = en ? "Reset password" : "Redefinir senha";
        String ignore = en
                ? "Wasn't you? You can ignore this email: your password stays the same."
                : "Não foi você? Pode ignorar este email: sua senha continua a mesma.";
        String copyLink = en ? "Button not working? Paste this link in your browser:" : "O botão não abre? Copie este link no navegador:";

        String text = title + "\n\n" + body + "\n\n" + link + "\n\n" + ignore + "\n";
        String html = layout(frontendUrl, eyebrow, title, body, button, link, ignore,
                esc(copyLink) + "<br><a href=\"" + esc(link) + "\" style=\"color:" + INDIGO + ";word-break:break-all\">" + esc(link) + "</a>",
                en);
        return new EmailMessage(to, subject, text, html, idempotencyKey);
    }

    public static EmailMessage changed(String to, String name, String frontendUrl, String supportEmail,
                                       LanguageEnum language, String idempotencyKey) {
        boolean en = language == LanguageEnum.EN;
        String first = firstName(name);
        String subject = en ? "Money Flow: your password was changed" : "Money Flow: sua senha foi alterada";
        String eyebrow = en ? "Password changed" : "Senha alterada";
        String title = en
                ? (first == null ? "Your password was changed." : "Your password was changed, " + first + ".")
                : (first == null ? "Sua senha foi trocada." : "Sua senha foi trocada, " + first + ".");
        String body = en
                ? "Your account's password was just changed and, for safety, every open session was ended. Sign in again with the new password."
                : "A senha da sua conta acabou de ser alterada e, por segurança, encerramos todas as sessões abertas. Entre de novo com a senha nova.";
        String button = en ? "Sign in to Money Flow" : "Entrar no Money Flow";
        String notYou = en
                ? "Wasn't you? Reset your password now and write to " + supportEmail + "."
                : "Não foi você? Redefina a senha agora e escreva para " + supportEmail + ".";
        String why = en ? "We send this notice whenever your account's password changes." : "Enviamos este aviso sempre que a senha da conta muda.";

        String text = title + "\n\n" + body + "\n" + frontendUrl + "\n\n" + notYou + "\n";
        String html = layout(frontendUrl, eyebrow, title, body, button, frontendUrl, notYou, esc(why), en);
        return new EmailMessage(to, subject, text, html, idempotencyKey);
    }

    //---- Card on the app's paper color: brand, eyebrow, title, body, ink button with lime text, note, footer.
    private static String layout(String frontendUrl, String eyebrow, String title, String body, String button,
                                 String href, String note, String footerHtml, boolean en) {
        String noReply = en ? "Money Flow · Automatic email, do not reply" : "Money Flow · Email automático, não responda";
        return "<!DOCTYPE html><html lang=\"" + (en ? "en" : "pt-BR") + "\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><meta name=\"color-scheme\" content=\"light\">"
                + "<title>" + esc(title) + "</title></head>"
                + "<body style=\"margin:0;padding:0;background:" + BACKDROP + "\">"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"background:" + BACKDROP + "\"><tr><td align=\"center\" style=\"padding:40px 16px\">"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"max-width:560px;background:" + PAPER + ";border:1px solid " + LINE + "\">"
                //---- Brand
                + "<tr><td style=\"padding:28px 40px 0 40px\"><table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tr>"
                + "<td style=\"padding-right:10px;vertical-align:middle\"><img src=\"" + esc(trimSlash(frontendUrl)) + "/icon-192.png\" width=\"26\" height=\"26\" alt=\"\" style=\"display:block;border:0\"></td>"
                + "<td style=\"vertical-align:middle;font-family:" + DISPLAY + ";font-size:17px;font-weight:600;letter-spacing:-0.02em;color:" + INK + "\">money flow</td>"
                + "</tr></table></td></tr>"
                //---- Body
                + "<tr><td style=\"padding:40px 40px 36px 40px\">"
                + "<p style=\"margin:0 0 18px 0;font-family:" + MONO + ";font-size:12px;line-height:16px;letter-spacing:0.07em;text-transform:uppercase;color:" + INDIGO + "\">"
                + "<span style=\"display:inline-block;width:7px;height:7px;background:" + INDIGO + ";margin-right:8px;vertical-align:1px\"></span>" + esc(eyebrow) + "</p>"
                + "<h1 style=\"margin:0 0 18px 0;font-family:" + DISPLAY + ";font-size:34px;line-height:40px;font-weight:400;letter-spacing:-0.02em;color:" + INK + "\">" + esc(title) + "</h1>"
                + "<p style=\"margin:0 0 24px 0;font-family:" + BODY + ";font-size:16px;line-height:25px;color:" + INK + "\">" + esc(body) + "</p>"
                + "<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tr><td style=\"background:" + INK + "\">"
                + "<a href=\"" + esc(href) + "\" style=\"display:inline-block;padding:16px 26px;font-family:" + BODY + ";font-size:16px;font-weight:600;line-height:20px;color:" + LIME + ";text-decoration:none\">"
                + esc(button) + " &rarr;</a></td></tr></table>"
                + "<p style=\"margin:24px 0 0 0;font-family:" + BODY + ";font-size:14px;line-height:21px;color:" + MUTED + "\">" + esc(note) + "</p>"
                + "</td></tr>"
                //---- Footer
                + "<tr><td style=\"padding:20px 40px 28px 40px;border-top:1px solid " + LINE + "\">"
                + "<p style=\"margin:0 0 8px 0;font-family:" + BODY + ";font-size:12px;line-height:18px;color:" + MUTED + "\">" + footerHtml + "</p>"
                + "<p style=\"margin:0;font-family:" + MONO + ";font-size:11px;line-height:16px;letter-spacing:0.07em;text-transform:uppercase;color:" + MUTED + "\">" + esc(noReply) + "</p>"
                + "</td></tr>"
                + "</table></td></tr></table></body></html>";
    }

    //---- First word of the name, first letter upper case: "guilherme silva" -> "Guilherme".
    static String firstName(String name) {
        if (name == null || name.isBlank())
            return null;
        String first = name.trim().split("\\s+")[0];
        return first.substring(0, 1).toUpperCase(Locale.ROOT) + first.substring(1);
    }

    private static String trimSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String esc(String value) {
        return HtmlUtils.htmlEscape(value, "UTF-8");
    }
}
