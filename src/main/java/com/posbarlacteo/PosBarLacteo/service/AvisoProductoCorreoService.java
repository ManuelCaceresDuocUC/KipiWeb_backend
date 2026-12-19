package com.posbarlacteo.PosBarLacteo.service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.posbarlacteo.PosBarLacteo.security.LimiteSolicitudes;

/**
 * Avisa por correo a los administradores cuando un cajero vende un producto no registrado (solo monto).
 * Se envía DESPUÉS de confirmar la venta y en segundo plano: un fallo del correo nunca afecta la venta.
 * Un correo por venta (con todos sus códigos) y tope por empresa para que un error de escaneo repetido no llene
 * la bandeja; el aviso igual queda en el panel de Inventario.
 */
@Service
public class AvisoProductoCorreoService {

    private static final Logger log = LoggerFactory.getLogger(AvisoProductoCorreoService.class);
    private static final DateTimeFormatter FECHA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final Locale CL = Locale.forLanguageTag("es-CL");
    private static final int MAX_CORREOS_POR_HORA = 20;

    private final CorreosEmpresa correos;
    private final MailService mail;
    private final CatalogoService catalogo;
    private final LimiteSolicitudes limite;
    private final boolean habilitado;
    private final String portal;

    public AvisoProductoCorreoService(CorreosEmpresa correos, MailService mail, CatalogoService catalogo,
                                      LimiteSolicitudes limite,
                                      @Value("${avisos.correo-producto-habilitado:true}") boolean habilitado,
                                      @Value("${app.frontend.url:https://www.kipipos.cl}") String frontendUrl) {
        this.correos = correos;
        this.mail = mail;
        this.catalogo = catalogo;
        this.limite = limite;
        this.habilitado = habilitado;
        this.portal = frontendUrl.replaceAll("/+$", "") + "/inventario";
    }

    /** codigos: código escaneado -> monto cobrado. Llamar solo cuando la venta ya quedó confirmada. */
    public void enviarAsync(Long empresaId, String empresa, String sucursal, String cajero, Long ventaId,
                            Map<String, Double> codigos) {
        if (!habilitado || codigos == null || codigos.isEmpty() || !mail.habilitado()) return;
        if (!limite.permitir("aviso-producto|" + empresaId, MAX_CORREOS_POR_HORA, Duration.ofHours(1))) {
            log.info("Correo de producto no registrado omitido para la empresa {} (tope por hora)", empresaId);
            return;
        }
        final LocalDateTime ahora = LocalDateTime.now();
        CompletableFuture.runAsync(() -> {
            try {
                List<String> destinos = correos.administradores(empresaId);
                if (destinos.isEmpty()) return;
                StringBuilder lineas = new StringBuilder();
                for (Map.Entry<String, Double> e : codigos.entrySet()) {
                    String sugerencia = catalogo.descripcionLocal(e.getKey());
                    lineas.append("  - Código ").append(e.getKey())
                          .append(sugerencia != null ? " (" + sugerencia + ")" : "")
                          .append(": cobrado $").append(String.format(CL, "%,.0f", e.getValue())).append('\n');
                }
                String asunto = "KIPI: se vendió un producto no registrado en " + limpiar(empresa);
                String cuerpo = "Hola,\n\n"
                        + "En caja se escaneó un producto que no está registrado en tu inventario y el cajero cobró solo el monto.\n\n"
                        + "Sucursal: " + limpiar(sucursal) + "\n"
                        + "Cajero: " + limpiar(cajero) + "\n"
                        + "Venta N° " + ventaId + " · " + FECHA_HORA.format(ahora) + "\n\n"
                        + "Productos:\n" + lineas + "\n"
                        + "Para registrarlo entra a Inventario y usa \"Registrar producto\" en el aviso amarillo:\n"
                        + portal + "\n\n"
                        + "Revisa que el monto cobrado sea el correcto. Si el código estaba mal leído, puedes descartar el aviso.\n\n"
                        + "KIPI";
                int enviados = 0;
                for (String d : destinos) {
                    try {
                        mail.enviarTexto(d, asunto, cuerpo, null);
                        enviados++;
                    } catch (RuntimeException ex) {
                        log.warn("No se pudo avisar producto no registrado (venta {}) a {}: {}", ventaId, d, ex.getMessage());
                    }
                }
                log.info("Aviso de producto no registrado (venta {}) enviado a {} de {} administradores", ventaId, enviados, destinos.size());
            } catch (RuntimeException ex) {
                log.warn("No se pudo preparar el aviso de producto no registrado (venta {}): {}", ventaId, ex.getMessage());
            }
        });
    }

    private static String limpiar(String s) {
        return s == null ? "" : s.replaceAll("[\\r\\n]+", " ").trim();
    }
}
