package com.example.AppSegurity.Services;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.HtmlUtils;

@Service
public class EmailService {

    // Railway bloquea los puertos SMTP salientes en sus planes Free/Trial/Hobby: el correo sale por la API HTTPS de Brevo.
    @Value("${brevo.api.key:}")
    private String brevoApiKey;

    @Value("${brevo.sender.email:}")
    private String senderEmail;

    @Value("${brevo.sender.name:UPC Proctor}")
    private String senderName;

    private final RestClient restClient = RestClient.create("https://api.brevo.com/v3");

    private void enviarCorreoBrevo(String destinatario, String asunto, String htmlContenido) {
        if (brevoApiKey == null || brevoApiKey.isBlank() || senderEmail == null || senderEmail.isBlank()) {
            throw new IllegalStateException("BREVO_API_KEY o BREVO_SENDER_EMAIL no estan configuradas.");
        }
        Map<String, Object> body = Map.of(
                "sender", Map.of("name", senderName, "email", senderEmail),
                "to", List.of(Map.of("email", destinatario)),
                "subject", asunto,
                "htmlContent", htmlContenido
        );
        restClient.post()
                .uri("/smtp/email")
                .header("api-key", brevoApiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }

    /** Describe el fallo sin la API Key ni el OTP: código HTTP y cuerpo de Brevo cuando los hay. */
    private static String describirError(Exception e) {
        if (e instanceof RestClientResponseException r) {
            return "HTTP " + r.getStatusCode().value() + " de Brevo: " + r.getResponseBodyAsString();
        }
        return e.getMessage();
    }

    /**
     * Todo texto que no haya escrito este archivo (nombre de una persona, el motivo libre que redacta un docente al
     * resolver una apelación, etc.) se escapa antes de entrar al HTML del correo. Sin esto, ese texto se insertaba
     * tal cual en el cuerpo del mensaje: alguien podía romper la plantilla o colar enlaces/estilos falsos dentro de
     * un correo que de verdad sale de la cuenta institucional — un vector de phishing cómodo si una cuenta se
     * compromete, aunque los clientes de correo ya bloquean la ejecución de JavaScript.
     */
    private static String escapar(String texto) {
        return texto == null ? "" : HtmlUtils.htmlEscape(texto);
    }

    private static String envolverHtmlInstitucional(String subtitulo, String cuerpoHtml) {
        return "<!DOCTYPE html><html><body style=\"margin:0;padding:24px 12px;background-color:#F4F6F6;font-family:'Segoe UI',Arial,sans-serif;color:#2C3E50;\">"
                + "<div style=\"max-width:580px;margin:0 auto;background-color:#FFFFFF;border:1px solid #DCE2E0;border-radius:4px;overflow:hidden;\">"
                + "<div style=\"border-top:4px solid #004D1E;padding:20px 28px 16px 28px;border-bottom:1px solid #E5E7E9;\">"
                + "<div style=\"font-size:16px;font-weight:700;color:#004D1E;\">Universidad Popular del Cesar</div>"
                + "<div style=\"font-size:12px;color:#68757A;margin-top:3px;\">" + subtitulo + "</div>"
                + "</div>"
                + "<div style=\"padding:28px;font-size:14px;line-height:1.6;color:#2C3E50;\">"
                + cuerpoHtml
                + "</div>"
                + "<div style=\"background-color:#F8FAF9;padding:14px 28px;border-top:1px solid #E5E7E9;font-size:11px;color:#7F8C8D;line-height:1.5;\">"
                + "Mensaje autom&aacute;tico del sistema UPC Proctor. Por favor no responda a este correo.<br>"
                + "&copy; 2026 Universidad Popular del Cesar &middot; Valledupar, Cesar, Colombia."
                + "</div>"
                + "</div></body></html>";
    }

    @Async
    public void enviarResolucionApelacion(String correoEstudiante, String nombreEstudiante, String codigoExamen, boolean esAprobada, String motivoProfesor) {
        try {
            String nombreEstudianteSeguro = escapar(nombreEstudiante);
            String codigoExamenSeguro = escapar(codigoExamen);
            String motivoProfesorSeguro = escapar(motivoProfesor);

            String colorEstado = esAprobada ? "#1E7B3A" : "#B42318";
            String textoEstado = esAprobada ? "APROBADA (SANCI&Oacute;N LEVANTADA)" : "RECHAZADA (SANCI&Oacute;N MANTENIDA)";

            String parrafoContexto = esAprobada
                    ? "Tras revisar la evidencia t&eacute;cnica recopilada durante la sesi&oacute;n, se determin&oacute; que las anomal&iacute;as detectadas no constituyen una falta al reglamento estudiantil."
                    : "Tras auditar la evidencia recopilada durante la sesi&oacute;n, se ratific&oacute; la existencia de incidencias que contravienen el reglamento de integridad acad&eacute;mica.";

            String cuerpo = "<p style=\"margin:0 0 14px 0;\">Estimado/a estudiante <strong>" + nombreEstudianteSeguro + "</strong>,</p>"
                    + "<p style=\"margin:0 0 14px 0;\">Le informamos que su solicitud de segunda revisi&oacute;n correspondiente al examen <strong>" + codigoExamenSeguro + "</strong> ha sido resuelta por el cuerpo docente.</p>"
                    + "<p style=\"margin:0 0 20px 0;\">" + parrafoContexto + "</p>"
                    + "<div style=\"margin:0 0 20px 0;padding:16px 18px;border:1px solid #DCE2E0;border-left:3px solid " + colorEstado + ";background-color:#F8FAF9;border-radius:3px;\">"
                    + "<div style=\"color:" + colorEstado + ";font-size:13px;font-weight:700;letter-spacing:0.4px;margin-bottom:8px;\">VEREDICTO: " + textoEstado + "</div>"
                    + "<div style=\"font-size:11px;color:#68757A;font-weight:600;text-transform:uppercase;margin-bottom:4px;\">Motivo registrado</div>"
                    + "<div style=\"font-size:14px;color:#2C3E50;line-height:1.5;\">" + motivoProfesorSeguro + "</div>"
                    + "</div>"
                    + "<p style=\"margin:0;font-size:12px;color:#68757A;\">Esta decisi&oacute;n tiene car&aacute;cter definitivo conforme a la normativa institucional.</p>";

            String htmlTemplate = envolverHtmlInstitucional("Comit&eacute; de Integridad Institucional &middot; UPC Proctor", cuerpo);
            enviarCorreoBrevo(correoEstudiante, "Resolucion de Segunda Revision - Examen: " + codigoExamen, htmlTemplate);

        } catch (Exception e) {
            System.err.println("Error enviando el correo (Brevo) a: " + correoEstudiante + ": " + describirError(e));
        }
    }

    @Async
    public void enviarCodigoVerificacion(String correo, String nombre, String codigoOtp, String rol) {
        System.out.println("[REGISTRO OTP] Solicitado para " + correo + " (" + rol + ")");
        try {
            String nombreDest = escapar((nombre != null && !nombre.isBlank()) ? nombre : "Usuario Institucional");
            String rolTexto = "PROFESOR".equalsIgnoreCase(rol) ? "Docente" : "Estudiante";
            String otpSeguro = escapar(codigoOtp);

            String cuerpo = "<p style=\"margin:0 0 14px 0;\">Hola, <strong>" + nombreDest + "</strong>.</p>"
                    + "<p style=\"margin:0 0 20px 0;\">Usa el siguiente c&oacute;digo de verificaci&oacute;n para completar tu registro como <strong>" + rolTexto + "</strong> en UPC Proctor:</p>"
                    + "<div style=\"margin:0 0 20px 0;background-color:#F4F6F6;border:1px solid #DCE2E0;border-radius:4px;padding:14px 24px;text-align:center;\">"
                    + "<span style=\"font-family:Consolas,'Courier New',monospace;font-size:28px;font-weight:700;letter-spacing:6px;color:#004D1E;\">" + otpSeguro + "</span>"
                    + "</div>"
                    + "<p style=\"margin:0;font-size:12px;color:#68757A;\">Este c&oacute;digo vence en 10 minutos. Si no solicitaste este registro, puedes ignorar este mensaje.</p>";

            String htmlTemplate = envolverHtmlInstitucional("UPC Proctor &middot; Verificaci&oacute;n de Registro", cuerpo);
            enviarCorreoBrevo(correo, "Código de Verificación - Registro UPC Proctor", htmlTemplate);
            System.out.println("[REGISTRO OTP] Correo enviado exitosamente a " + correo);
        } catch (Exception e) {
            System.err.println("[REGISTRO OTP ERROR] No se pudo despachar el correo (Brevo) a " + correo + ": " + describirError(e));
        }
    }

    @Async
    public void enviarCodigoRecuperacion(String correo, String nombre, String codigoOtp) {
        System.out.println("[RECUPERACIÓN OTP] Solicitado para " + correo);
        try {
            String nombreDest = escapar((nombre != null && !nombre.isBlank()) ? nombre : "Usuario Institucional");
            String otpSeguro = escapar(codigoOtp);

            String cuerpo = "<p style=\"margin:0 0 14px 0;\">Hola, <strong>" + nombreDest + "</strong>.</p>"
                    + "<p style=\"margin:0 0 20px 0;\">Recibimos una solicitud para restablecer la contrase&ntilde;a de tu cuenta institucional. Ingresa el siguiente c&oacute;digo de verificaci&oacute;n:</p>"
                    + "<div style=\"margin:0 0 20px 0;background-color:#F4F6F6;border:1px solid #DCE2E0;border-radius:4px;padding:14px 24px;text-align:center;\">"
                    + "<span style=\"font-family:Consolas,'Courier New',monospace;font-size:28px;font-weight:700;letter-spacing:6px;color:#004D1E;\">" + otpSeguro + "</span>"
                    + "</div>"
                    + "<p style=\"margin:0;font-size:12px;color:#68757A;\">Este c&oacute;digo vence en 10 minutos. Si no solicitaste este cambio, puedes ignorar este mensaje.</p>";

            String htmlTemplate = envolverHtmlInstitucional("UPC Proctor &middot; Recuperaci&oacute;n de Acceso", cuerpo);
            enviarCorreoBrevo(correo, "Restablecimiento de Contraseña - UPC Proctor", htmlTemplate);
            System.out.println("[RECUPERACIÓN OTP] Correo enviado exitosamente a " + correo);
        } catch (Exception e) {
            System.err.println("[RECUPERACIÓN OTP ERROR] Fallo envío (Brevo) a " + correo + ": " + describirError(e));
        }
    }
}