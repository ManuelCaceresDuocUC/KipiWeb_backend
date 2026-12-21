package com.posbarlacteo.PosBarLacteo.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.posbarlacteo.PosBarLacteo.exception.NegocioException;
import com.posbarlacteo.PosBarLacteo.exception.RecursoNoEncontradoException;
import com.posbarlacteo.PosBarLacteo.model.CatalogoGlobal;
import com.posbarlacteo.PosBarLacteo.model.PropuestaCatalogo;
import com.posbarlacteo.PosBarLacteo.model.PropuestaCatalogoVoto;
import com.posbarlacteo.PosBarLacteo.repository.CatalogoGlobalRepository;
import com.posbarlacteo.PosBarLacteo.repository.PropuestaCatalogoRepository;
import com.posbarlacteo.PosBarLacteo.repository.PropuestaCatalogoVotoRepository;

/**
 * Catálogo que crece con lo que crean los clientes: cuando {@code catalogo.propuestas-minimo-empresas} empresas
 * distintas crean un producto con el mismo código de barras (y el catálogo no lo tiene), se arma una propuesta y el
 * dueño la aprueba o la descarta desde su panel. Los productos de las empresas no se tocan en ningún caso.
 */
@Service
public class PropuestaCatalogoService {

    private static final Logger log = LoggerFactory.getLogger(PropuestaCatalogoService.class);

    private final PropuestaCatalogoRepository propuestas;
    private final PropuestaCatalogoVotoRepository votos;
    private final CatalogoGlobalRepository catalogo;
    private final TransactionTemplate tx;
    private final int minimoEmpresas;

    public PropuestaCatalogoService(PropuestaCatalogoRepository propuestas, PropuestaCatalogoVotoRepository votos,
                                    CatalogoGlobalRepository catalogo,
                                    PlatformTransactionManager tm,
                                    @Value("${catalogo.propuestas-minimo-empresas:3}") int minimoEmpresas) {
        this.propuestas = propuestas;
        this.votos = votos;
        this.catalogo = catalogo;
        this.tx = new TransactionTemplate(tm);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.minimoEmpresas = Math.max(2, minimoEmpresas);
    }

    // ------------------------------------------------------------------------------------------
    // Registro (desde la creación de productos de las empresas)
    // ------------------------------------------------------------------------------------------

    /**
     * Anota que una empresa creó un producto con este código. Nunca lanza error ni retrasa la operación original:
     * si hay una transacción en curso espera a que termine bien, y cualquier falla solo queda en el log.
     */
    public void registrar(Long empresaId, String codigo, String nombre, String categoria) {
        try {
            String c = codigo == null ? "" : codigo.trim();
            String n = nombre == null ? "" : nombre.trim();
            if (empresaId == null || !esCodigoComercial(c) || n.length() < 2) return;
            Runnable tarea = () -> {
                try {
                    if (catalogo.existsById(c)) return;
                    tx.executeWithoutResult(s -> registrarEnTransaccion(empresaId, c, recortar(n, 255), recortar(categoria, 255)));
                } catch (Exception e) {
                    log.warn("No se pudo anotar la propuesta de catálogo {}: {}", c, e.getMessage());
                }
            };
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCommit() { tarea.run(); }
                });
            } else {
                tarea.run();
            }
        } catch (Exception e) {
            log.warn("No se pudo anotar la propuesta de catálogo: {}", e.getMessage());
        }
    }

    private void registrarEnTransaccion(Long empresaId, String codigo, String nombre, String categoria) {
        PropuestaCatalogo p = propuestas.findById(codigo).orElse(null);
        if (p != null && (PropuestaCatalogo.APROBADA.equals(p.getEstado()) || PropuestaCatalogo.DESCARTADA.equals(p.getEstado()))) return;
        if (votos.existsByCodigoBarrasAndEmpresaId(codigo, empresaId)) return;

        PropuestaCatalogoVoto v = new PropuestaCatalogoVoto();
        v.setCodigoBarras(codigo);
        v.setEmpresaId(empresaId);
        v.setNombre(nombre);
        v.setCategoria(categoria);
        if (p == null) {
            p = new PropuestaCatalogo();
            p.setCodigoBarras(codigo);
            p.setNombreSugerido(nombre);
            propuestas.saveAndFlush(p);
        }
        votos.saveAndFlush(v);

        List<PropuestaCatalogoVoto> todos = votos.findByCodigoBarrasOrderByCreadoDesc(codigo);
        p.setEmpresas(todos.size());
        p.setNombreSugerido(masRepetido(todos, true));
        p.setCategoriaSugerida(masRepetido(todos, false));
        p.setActualizado(LocalDateTime.now());
        if (PropuestaCatalogo.ACUMULANDO.equals(p.getEstado()) && todos.size() >= minimoEmpresas) {
            p.setEstado(PropuestaCatalogo.POR_REVISAR);
            log.info("Propuesta de catálogo lista para revisar: {} ({} empresas)", codigo, todos.size());
        }
        propuestas.save(p);
    }

    /** Valor más repetido (sin distinguir mayúsculas ni espacios); a igualdad gana el más reciente (la lista viene del más nuevo). */
    private static String masRepetido(List<PropuestaCatalogoVoto> lista, boolean nombre) {
        Map<String, Integer> cuenta = new LinkedHashMap<>();
        Map<String, String> original = new LinkedHashMap<>();
        for (PropuestaCatalogoVoto v : lista) {
            String valor = nombre ? v.getNombre() : v.getCategoria();
            if (valor == null || valor.isBlank()) continue;
            String k = valor.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
            cuenta.merge(k, 1, Integer::sum);
            original.putIfAbsent(k, valor.trim());
        }
        String mejor = null;
        int max = 0;
        for (Map.Entry<String, Integer> e : cuenta.entrySet()) {
            if (e.getValue() > max) { max = e.getValue(); mejor = e.getKey(); }
        }
        return mejor == null ? (nombre ? "" : null) : original.get(mejor);
    }

    /**
     * Código de barras comercial: solo dígitos, EAN-8 / UPC-A / EAN-13 / GTIN-14 con dígito verificador correcto, y fuera
     * del rango que GS1 reserva para uso interno de cada comercio (prefijos 02 y 20 a 29), que es el que usa KIPIPOS.
     */
    static boolean esCodigoComercial(String c) {
        if (c == null || !c.matches("\\d{8}|\\d{12}|\\d{13}|\\d{14}")) return false;
        if (c.length() == 13 && (c.startsWith("2") || c.startsWith("02"))) return false;
        if (c.length() == 14 && c.startsWith("0") && c.charAt(1) == '2') return false;
        int suma = 0;
        for (int i = 0; i < c.length() - 1; i++) {
            int d = c.charAt(c.length() - 2 - i) - '0';
            suma += (i % 2 == 0) ? d * 3 : d;
        }
        return (10 - suma % 10) % 10 == c.charAt(c.length() - 1) - '0';
    }

    // ------------------------------------------------------------------------------------------
    // Panel del dueño
    // ------------------------------------------------------------------------------------------

    public Map<String, Object> listar(String estado) {
        String e = estado == null || estado.isBlank() ? PropuestaCatalogo.POR_REVISAR : estado.trim().toUpperCase(Locale.ROOT);
        List<Map<String, Object>> items = new ArrayList<>();
        for (PropuestaCatalogo p : propuestas.findByEstadoOrderByActualizadoDesc(e)) {
            items.add(vista(p, false));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("porRevisar", propuestas.countByEstado(PropuestaCatalogo.POR_REVISAR));
        m.put("acumulando", propuestas.countByEstado(PropuestaCatalogo.ACUMULANDO));
        m.put("minimoEmpresas", minimoEmpresas);
        m.put("items", items);
        return m;
    }

    public Map<String, Object> detalle(String codigo) {
        return vista(buscar(codigo), true);
    }

    /** Agrega el producto al catálogo con los datos que el dueño confirma (precargados con lo más repetido). */
    public Map<String, Object> aprobar(String codigo, Map<String, Object> cuerpo) {
        return tx.execute(s -> {
            PropuestaCatalogo p = buscar(codigo);
            if (catalogo.existsById(p.getCodigoBarras())) throw new NegocioException("Ese código ya está en el catálogo.");
            String nombre = texto(cuerpo, "nombre");
            if (nombre.isEmpty()) nombre = p.getNombreSugerido();
            if (nombre.length() < 2) throw new NegocioException("Falta el nombre del producto.");
            CatalogoGlobal c = new CatalogoGlobal();
            c.setCodigoBarras(p.getCodigoBarras());
            c.setNombre(recortar(nombre, 255));
            c.setMarca(vacioANulo(recortar(texto(cuerpo, "marca"), 120)));
            c.setCantidad(vacioANulo(recortar(texto(cuerpo, "cantidad"), 60)));
            String cat = texto(cuerpo, "categoria");
            c.setCategoria(vacioANulo(recortar(cat.isEmpty() ? p.getCategoriaSugerida() : cat, 255)));
            c.setFuente(CatalogoGlobal.FUENTE_KIPI);
            catalogo.save(c);
            p.setEstado(PropuestaCatalogo.APROBADA);
            p.setResueltoEn(LocalDateTime.now());
            propuestas.save(p);
            return vista(p, false);
        });
    }

    public Map<String, Object> descartar(String codigo) {
        return tx.execute(s -> {
            PropuestaCatalogo p = buscar(codigo);
            p.setEstado(PropuestaCatalogo.DESCARTADA);
            p.setResueltoEn(LocalDateTime.now());
            propuestas.save(p);
            return vista(p, false);
        });
    }

    private PropuestaCatalogo buscar(String codigo) {
        return propuestas.findById(codigo == null ? "" : codigo.trim())
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe esa propuesta."));
    }

    private Map<String, Object> vista(PropuestaCatalogo p, boolean conVotos) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("codigo", p.getCodigoBarras());
        m.put("estado", p.getEstado());
        m.put("nombreSugerido", p.getNombreSugerido());
        m.put("categoriaSugerida", p.getCategoriaSugerida());
        m.put("empresas", p.getEmpresas());
        m.put("actualizado", p.getActualizado());
        m.put("resueltoEn", p.getResueltoEn());
        // Siempre se muestran los nombres que escribió cada empresa, con cuántas lo escribieron igual
        Map<String, Integer> nombres = new LinkedHashMap<>();
        for (PropuestaCatalogoVoto v : votos.findByCodigoBarrasOrderByCreadoDesc(p.getCodigoBarras())) {
            nombres.merge(v.getNombre(), 1, Integer::sum);
        }
        List<Map<String, Object>> variantes = new ArrayList<>();
        nombres.forEach((n, c) -> { Map<String, Object> x = new LinkedHashMap<>(); x.put("nombre", n); x.put("veces", c); variantes.add(x); });
        m.put("nombres", variantes);
        return m;
    }

    private static String texto(Map<String, Object> m, String k) {
        Object o = m == null ? null : m.get(k);
        return o == null ? "" : String.valueOf(o).trim();
    }
    private static String recortar(String s, int max) { String t = s == null ? "" : s.trim(); return t.length() > max ? t.substring(0, max) : t; }
    private static String vacioANulo(String s) { return s == null || s.isBlank() ? null : s; }
}
