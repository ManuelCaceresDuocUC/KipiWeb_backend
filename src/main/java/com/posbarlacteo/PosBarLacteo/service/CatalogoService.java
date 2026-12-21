package com.posbarlacteo.PosBarLacteo.service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.posbarlacteo.PosBarLacteo.dto.ImportarProductosRequest;
import com.posbarlacteo.PosBarLacteo.dto.ImportarProductosRequest.Fila;
import com.posbarlacteo.PosBarLacteo.exception.NegocioException;
import com.posbarlacteo.PosBarLacteo.model.CatalogoGlobal;
import com.posbarlacteo.PosBarLacteo.model.Producto;
import com.posbarlacteo.PosBarLacteo.repository.CatalogoGlobalRepository;
import com.posbarlacteo.PosBarLacteo.repository.ProductoRepository;
import com.posbarlacteo.PosBarLacteo.security.AuthPrincipal;

/**
 * Catálogo global de productos (datos de referencia) y su cruce con los productos de cada empresa.
 *
 * Qué es de quién:
 *  - catalogo_global: compartido, solo lectura para las empresas (código, nombre, marca, contenido).
 *  - pos_productos: de cada empresa (su precio, costo, categoría, activo).
 *  - inventario_sucursal: stock por sucursal.
 * El "cruce" es unir ambos por código de barras, siempre filtrando por la empresa del usuario.
 */
@Service
public class CatalogoService {

    private static final Logger log = LoggerFactory.getLogger(CatalogoService.class);
    private static final int MAX_RESULTADOS = 20;
    private static final long CACHE_NEGATIVA_MS = 6L * 60 * 60 * 1000;
    private static final String URL_OFF =
            "https://world.openfoodfacts.org/api/v2/product/%s.json?fields=code,product_name,product_name_es,generic_name,brands,quantity,categories,image_front_small_url,image_small_url";

    private final CatalogoGlobalRepository catalogo;
    private final com.posbarlacteo.PosBarLacteo.repository.CatalogoImagenRepository imagenes;
    private final ProductoRepository productos;
    private final ProductoImportService importService;
    private final ObjectMapper json = new ObjectMapper();
    private final RestTemplate http;
    private final String userAgent;
    private final boolean consultarOff;
    /** Códigos que Open Food Facts no conoce: evita volver a preguntar en cada escaneo. */
    private final Map<String, Long> noEncontrados = new ConcurrentHashMap<>();

    public CatalogoService(CatalogoGlobalRepository catalogo, com.posbarlacteo.PosBarLacteo.repository.CatalogoImagenRepository imagenes,
                           ProductoRepository productos,
                           ProductoImportService importService,
                           @Value("${app.catalogo.off-habilitado:true}") boolean consultarOff,
                           @Value("${app.catalogo.user-agent:KIPIPOS/1.0 (https://www.kipipos.cl)}") String userAgent) {
        this.catalogo = catalogo;
        this.imagenes = imagenes;
        this.productos = productos;
        this.importService = importService;
        this.consultarOff = consultarOff;
        this.userAgent = userAgent;
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(2500);
        f.setReadTimeout(3500);
        this.http = new RestTemplate(f);
    }

    // ------------------------------------------------------------------------------------------
    // Consultas (cruce con la empresa del usuario)
    // ------------------------------------------------------------------------------------------

    /** Un código: el dato del catálogo (si existe) y el producto de la empresa con ese código (si lo tiene). */
    public Map<String, Object> porCodigo(AuthPrincipal p, String codigoCrudo) {
        String codigo = limpiarCodigo(codigoCrudo);
        Producto propio = codigo.isEmpty() ? null
                : productos.findByCodigoBarrasAndEmpresaId(codigo, p.empresaId()).orElse(null);
        CatalogoGlobal ref = codigo.isEmpty() ? null : buscarOConsultar(codigo);
        return armar(ref, propio, codigo);
    }

    /** Nombre sugerido solo desde el catálogo local (sin consultar Open Food Facts); null si no está. */
    public String descripcionLocal(String codigo) {
        return catalogo.findById(limpiarCodigo(codigo)).map(CatalogoService::descripcionSugerida).orElse(null);
    }

    /** Búsqueda por nombre/marca (o por prefijo de código si son solo dígitos), cruzada con la empresa. */
    public List<Map<String, Object>> buscar(AuthPrincipal p, String consulta) {
        String q = consulta == null ? "" : consulta.trim();
        if (q.length() < 2) return List.of();
        List<CatalogoGlobal> encontrados;
        if (q.matches("\\d{4,}")) {
            encontrados = catalogo.findByCodigoBarrasStartingWith(q, PageRequest.of(0, MAX_RESULTADOS));
        } else {
            String[] palabras = q.toLowerCase(Locale.ROOT).split("\\s+");
            // La primera palabra filtra en la base; las demás, en memoria (todas deben aparecer)
            List<CatalogoGlobal> candidatos = catalogo.buscar(palabras[0], PageRequest.of(0, 300));
            encontrados = candidatos.stream().filter(c -> {
                String texto = (nz(c.getNombre()) + " " + nz(c.getMarca())).toLowerCase(Locale.ROOT);
                for (int i = 1; i < palabras.length; i++) if (!texto.contains(palabras[i])) return false;
                return true;
            }).limit(MAX_RESULTADOS).collect(Collectors.toList());
        }
        Map<String, Producto> propios = propiosPorCodigo(p.empresaId(),
                encontrados.stream().map(CatalogoGlobal::getCodigoBarras).collect(Collectors.toList()));
        List<Map<String, Object>> salida = new ArrayList<>();
        for (CatalogoGlobal c : encontrados) salida.add(armar(c, propios.get(c.getCodigoBarras()), c.getCodigoBarras()));
        return salida;
    }

    private Map<String, Producto> propiosPorCodigo(Long empresaId, List<String> codigos) {
        Map<String, Producto> r = new HashMap<>();
        if (codigos.isEmpty()) return r;
        for (Producto pr : productos.findByEmpresaIdAndCodigoBarrasIn(empresaId, codigos)) r.put(pr.getCodigoBarras(), pr);
        return r;
    }

    private Map<String, Object> armar(CatalogoGlobal ref, Producto propio, String codigo) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("codigo", ref != null ? ref.getCodigoBarras() : codigo);
        if (ref != null) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("nombre", ref.getNombre());
            c.put("marca", ref.getMarca());
            c.put("cantidad", ref.getCantidad());
            c.put("categoria", ref.getCategoria());
            c.put("fuente", ref.getFuente());
            c.put("imagenUrl", ref.getImagenUrl());
            c.put("descripcionSugerida", descripcionSugerida(ref));
            m.put("catalogo", c);
        } else {
            m.put("catalogo", null);
        }
        if (propio != null) {
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("id", propio.getId());
            e.put("descripcion", propio.getDescripcion());
            e.put("precio", propio.getPrecio());
            e.put("costo", propio.getCosto());
            e.put("activo", Boolean.TRUE.equals(propio.getActivo()));
            m.put("producto", e);
        } else {
            m.put("producto", null);
        }
        m.put("enMiInventario", propio != null && Boolean.TRUE.equals(propio.getActivo()));
        return m;
    }

    /** "Papas Fritas Lays" + "140 g" → "Papas Fritas Lays 140 g" (sin repetir el contenido si ya viene en el nombre). */
    static String descripcionSugerida(CatalogoGlobal c) {
        String nombre = nz(c.getNombre()).trim();
        String marca = nz(c.getMarca()).trim();
        if (!marca.isEmpty()) {
            String primeraMarca = marca.split(",")[0].trim();
            if (!primeraMarca.isEmpty() && !nombre.toLowerCase(Locale.ROOT).contains(primeraMarca.toLowerCase(Locale.ROOT))) {
                nombre = nombre + " " + primeraMarca;
            }
        }
        String cant = nz(c.getCantidad()).trim();
        if (!cant.isEmpty() && !nombre.toLowerCase(Locale.ROOT).contains(cant.toLowerCase(Locale.ROOT))) nombre = nombre + " " + cant;
        return nombre.length() > 150 ? nombre.substring(0, 150).trim() : nombre;
    }

    // ------------------------------------------------------------------------------------------
    // Agregar a la empresa (usa el importador: mismas validaciones, código, stock inicial y categoría)
    // ------------------------------------------------------------------------------------------

    /** Crea (o actualiza) el producto de la empresa con los datos del catálogo + el precio que ponga la empresa. */
    @Transactional
    public Map<String, Object> agregarAMiInventario(AuthPrincipal p, Map<String, Object> cuerpo) {
        String codigo = limpiarCodigo(texto(cuerpo.get("codigo")));
        if (codigo.isEmpty()) throw new NegocioException("Falta el código de barras.");
        Double precio = numero(cuerpo.get("precio"));
        if (precio == null || precio <= 0) throw new NegocioException("Indica el precio de venta.");

        String descripcion = texto(cuerpo.get("descripcion")).trim();
        if (descripcion.isEmpty()) {
            CatalogoGlobal ref = buscarOConsultar(codigo);
            if (ref == null) throw new NegocioException("Ese código no está en el catálogo: agrégalo con su nombre.");
            descripcion = descripcionSugerida(ref);
        }

        // Copia de la foto (una por código, compartida): si falla, el producto se agrega igual, sin foto
        final boolean conFoto = copiarImagen(codigo);

        Fila f = new Fila();
        f.setFila(1);
        f.setCodigoBarras(codigo);
        f.setDescripcion(descripcion);
        f.setPrecio(precio);
        f.setCosto(numero(cuerpo.get("costo")));
        f.setStock(numero(cuerpo.get("stock")));
        f.setCategoria(texto(cuerpo.get("categoria")));
        f.setEsInsumo(Boolean.TRUE.equals(cuerpo.get("esInsumo")));

        ImportarProductosRequest req = new ImportarProductosRequest();
        req.setActualizarExistentes(true);
        req.setFilas(List.of(f));
        Map<String, Object> res = importService.importar(p, req);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> filas = (List<Map<String, Object>>) res.get("filas");
        Map<String, Object> fila = filas.get(0);
        if ("ERROR".equals(fila.get("estado"))) throw new NegocioException(String.valueOf(fila.get("mensaje")));
        if (conFoto) {
            productos.findByCodigoBarrasAndEmpresaId(codigo, p.empresaId()).ifPresent(pr -> {
                pr.setImagenCatalogo(true);
                productos.save(pr);
            });
        }
        return Map.of("estado", fila.get("estado"), "mensaje", fila.get("mensaje"), "codigo", fila.get("codigo"),
                "imagen", conFoto);
    }

    // ------------------------------------------------------------------------------------------
    // Fotos: copia propia (una por código) servida sin sesión
    // ------------------------------------------------------------------------------------------

    private static final int MAX_BYTES_IMAGEN = 300 * 1024;

    /** Foto guardada para ese código (para servirla), si existe. */
    public Optional<com.posbarlacteo.PosBarLacteo.model.CatalogoImagen> imagen(String codigo) {
        String c = limpiarCodigo(codigo);
        return c.matches("\\d{8,14}") ? imagenes.findById(c) : Optional.empty();
    }

    /** Guarda la foto del catálogo si aún no está. Devuelve true si el código queda con foto guardada. */
    boolean copiarImagen(String codigo) {
        try {
            if (imagenes.existsById(codigo)) return true;
            String url = catalogo.findById(codigo).map(CatalogoGlobal::getImagenUrl).map(CatalogoService::imagenValida).orElse(null);
            if (url == null) return false;
            HttpHeaders h = new HttpHeaders();
            h.set(HttpHeaders.USER_AGENT, userAgent);
            var resp = http.exchange(url, HttpMethod.GET, new HttpEntity<>(h), byte[].class);
            byte[] datos = resp.getBody();
            String tipo = resp.getHeaders().getContentType() == null ? "" : resp.getHeaders().getContentType().toString().toLowerCase(Locale.ROOT);
            if (datos == null || datos.length == 0 || datos.length > MAX_BYTES_IMAGEN
                    || !(tipo.startsWith("image/jpeg") || tipo.startsWith("image/png") || tipo.startsWith("image/webp"))) {
                return false;
            }
            com.posbarlacteo.PosBarLacteo.model.CatalogoImagen img = new com.posbarlacteo.PosBarLacteo.model.CatalogoImagen();
            img.setCodigoBarras(codigo);
            img.setTipo(tipo.split(";")[0].trim());
            img.setDatos(datos);
            imagenes.save(img);
            return true;
        } catch (Exception e) {
            log.warn("No se pudo copiar la foto de {}: {}", codigo, e.getMessage());
            return false;
        }
    }

    // ------------------------------------------------------------------------------------------
    // Catálogo: lectura local, con consulta puntual a Open Food Facts cuando no está
    // ------------------------------------------------------------------------------------------

    private CatalogoGlobal buscarOConsultar(String codigo) {
        Optional<CatalogoGlobal> local = catalogo.findById(codigo);
        if (local.isPresent()) return local.get();
        if (!consultarOff || !esGtin(codigo)) return null;
        Long vistoEn = noEncontrados.get(codigo);
        if (vistoEn != null && System.currentTimeMillis() - vistoEn < CACHE_NEGATIVA_MS) return null;
        CatalogoGlobal nuevo = consultarOpenFoodFacts(codigo);
        if (nuevo == null) {
            if (noEncontrados.size() > 5000) noEncontrados.clear();
            noEncontrados.put(codigo, System.currentTimeMillis());
            return null;
        }
        return catalogo.save(nuevo);
    }

    /** 1 llamada = 1 escaneo real de un usuario (condición de uso de Open Food Facts). */
    private CatalogoGlobal consultarOpenFoodFacts(String codigo) {
        try {
            HttpHeaders h = new HttpHeaders();
            h.set(HttpHeaders.USER_AGENT, userAgent);
            String cuerpo = http.exchange(String.format(URL_OFF, codigo), HttpMethod.GET, new HttpEntity<>(h), String.class).getBody();
            if (cuerpo == null) return null;
            JsonNode raiz = json.readTree(cuerpo);
            if (raiz.path("status").asInt(0) != 1) return null;
            JsonNode pr = raiz.path("product");
            String nombre = primero(pr.path("product_name_es").asText(""), pr.path("product_name").asText(""), pr.path("generic_name").asText(""));
            if (nombre.isBlank()) return null;
            CatalogoGlobal c = new CatalogoGlobal();
            c.setCodigoBarras(codigo);
            c.setNombre(recortar(nombre, 255));
            c.setMarca(recortar(pr.path("brands").asText(""), 120));
            c.setCantidad(recortar(pr.path("quantity").asText(""), 60));
            c.setCategoria(recortar(pr.path("categories").asText(""), 255));
            c.setImagenUrl(imagenValida(primero(pr.path("image_front_small_url").asText(""), pr.path("image_small_url").asText(""))));
            c.setFuente(CatalogoGlobal.FUENTE_OFF);
            return c;
        } catch (Exception e) {
            // Sin internet o servicio caído: el POS sigue funcionando, solo sin sugerencia
            log.warn("No se pudo consultar Open Food Facts para {}: {}", codigo, e.getMessage());
            return null;
        }
    }

    // ------------------------------------------------------------------------------------------
    // Administración del catálogo (panel del dueño)
    // ------------------------------------------------------------------------------------------

    /** Olvida que Open Food Facts no conocía este código (por ejemplo, tras aprobarlo en el catálogo propio). */
    public void olvidarNoEncontrado(String codigo) {
        noEncontrados.remove(limpiarCodigo(codigo));
    }

    public Map<String, Object> adminBuscar(String consulta) {
        String q = consulta == null ? "" : consulta.trim();
        List<CatalogoGlobal> res;
        if (q.length() < 2) res = List.of();
        else if (q.matches("\\d+")) res = catalogo.findByCodigoBarrasStartingWith(q, PageRequest.of(0, 30));
        else res = catalogo.buscar(q, PageRequest.of(0, 30));
        List<Map<String, Object>> items = new ArrayList<>();
        for (CatalogoGlobal c : res) items.add(adminVista(c));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", catalogo.count());
        m.put("items", items);
        return m;
    }

    @Transactional
    public Map<String, Object> adminEditar(String codigoCrudo, Map<String, Object> cuerpo) {
        CatalogoGlobal c = catalogo.findById(limpiarCodigo(codigoCrudo))
                .orElseThrow(() -> new com.posbarlacteo.PosBarLacteo.exception.RecursoNoEncontradoException("No existe ese producto en el catálogo."));
        String nombre = recortar(texto(cuerpo.get("nombre")), 255);
        if (nombre.length() < 2) throw new NegocioException("El nombre es obligatorio.");
        c.setNombre(nombre);
        c.setMarca(vacioANulo(recortar(texto(cuerpo.get("marca")), 120)));
        c.setCantidad(vacioANulo(recortar(texto(cuerpo.get("cantidad")), 60)));
        c.setCategoria(vacioANulo(recortar(texto(cuerpo.get("categoria")), 255)));
        if (cuerpo.containsKey("imagenUrl")) {
            String pedida = texto(cuerpo.get("imagenUrl")).trim();
            String valida = pedida.isEmpty() ? null : imagenValida(pedida);
            if (!pedida.isEmpty() && valida == null) {
                throw new NegocioException("La foto debe ser una dirección https de Open Food Facts, Beauty, Pet Food o Products.");
            }
            if (!java.util.Objects.equals(valida, c.getImagenUrl())) {
                c.setImagenUrl(valida);
                imagenes.deleteById(c.getCodigoBarras()); // la copia guardada era de la foto anterior
            }
        }
        c.setFuente(CatalogoGlobal.FUENTE_KIPI); // una edición propia no la pisa la próxima carga masiva
        c.setActualizado(LocalDateTime.now());
        return adminVista(catalogo.save(c));
    }

    @Transactional
    public Map<String, Object> adminEliminar(String codigoCrudo) {
        String codigo = limpiarCodigo(codigoCrudo);
        if (!catalogo.existsById(codigo)) throw new com.posbarlacteo.PosBarLacteo.exception.RecursoNoEncontradoException("No existe ese producto en el catálogo.");
        catalogo.deleteById(codigo);
        imagenes.deleteById(codigo);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("eliminado", codigo);
        return m;
    }

    private Map<String, Object> adminVista(CatalogoGlobal c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("codigo", c.getCodigoBarras());
        m.put("nombre", c.getNombre());
        m.put("marca", c.getMarca());
        m.put("cantidad", c.getCantidad());
        m.put("categoria", c.getCategoria());
        m.put("imagenUrl", c.getImagenUrl());
        m.put("fuente", c.getFuente());
        m.put("actualizado", c.getActualizado());
        m.put("conFotoGuardada", imagenes.existsById(c.getCodigoBarras()));
        return m;
    }

    private static String vacioANulo(String s) { return s == null || s.isBlank() ? null : s; }

    // ------------------------------------------------------------------------------------------
    // Carga masiva (la hace el dueño de KIPIPOS con el archivo filtrado por scripts/filtrar_off_chile.py)
    // ------------------------------------------------------------------------------------------

    /**
     * TSV con encabezado: codigo, nombre, marca, cantidad, categoria. Inserta lo nuevo y actualiza lo que viene de
     * Open Food Facts; no pisa datos de otras fuentes.
     */
    @Transactional
    public Map<String, Object> importarTsv(InputStream entrada) throws IOException {
        int nuevos = 0, actualizados = 0, omitidos = 0;
        List<CatalogoGlobal> lote = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(entrada, StandardCharsets.UTF_8))) {
            String linea = r.readLine();
            if (linea == null) throw new NegocioException("El archivo está vacío.");
            List<String> cab = List.of(linea.replace("\uFEFF", "").toLowerCase(Locale.ROOT).split("\t", -1));
            int iCod = cab.indexOf("codigo"), iNom = cab.indexOf("nombre"), iMar = cab.indexOf("marca"),
                iCan = cab.indexOf("cantidad"), iCat = cab.indexOf("categoria"), iImg = cab.indexOf("imagen");
            if (iCod < 0 || iNom < 0) throw new NegocioException("El encabezado debe incluir al menos: codigo, nombre.");
            while ((linea = r.readLine()) != null) {
                String[] c = linea.split("\t", -1);
                String codigo = limpiarCodigo(celda(c, iCod));
                String nombre = celda(c, iNom).trim();
                if (!esGtin(codigo) || nombre.isEmpty()) { omitidos++; continue; }
                Optional<CatalogoGlobal> existente = catalogo.findById(codigo);
                if (existente.isPresent() && !CatalogoGlobal.FUENTE_OFF.equals(existente.get().getFuente())) { omitidos++; continue; }
                CatalogoGlobal e = existente.orElseGet(CatalogoGlobal::new);
                if (existente.isPresent()) actualizados++; else nuevos++;
                e.setCodigoBarras(codigo);
                e.setNombre(recortar(nombre, 255));
                e.setMarca(recortar(celda(c, iMar), 120));
                e.setCantidad(recortar(celda(c, iCan), 60));
                e.setCategoria(recortar(celda(c, iCat), 255));
                // Si el archivo no trae la columna "imagen" no se pisa la foto que ya había
                if (iImg >= 0) e.setImagenUrl(imagenValida(celda(c, iImg)));
                e.setFuente(CatalogoGlobal.FUENTE_OFF);
                e.setActualizado(LocalDateTime.now());
                lote.add(e);
                if (lote.size() >= 500) { catalogo.saveAll(lote); lote.clear(); }
            }
        }
        if (!lote.isEmpty()) catalogo.saveAll(lote);
        noEncontrados.clear();
        return Map.of("nuevos", nuevos, "actualizados", actualizados, "omitidos", omitidos, "total", catalogo.count());
    }

    // ------------------------------------------------------------------------------------------
    // Utilidades
    // ------------------------------------------------------------------------------------------

    /** GTIN-8/12/13/14 (solo dígitos). Los códigos internos de KIPI (EAN-13 que empieza con 29) no son del catálogo. */
    static boolean esGtin(String c) {
        return c != null && c.matches("\\d{8}|\\d{12,14}") && !(c.length() == 13 && c.startsWith("29"));
    }

    /** Solo fotos servidas por los proyectos Open Food Facts / Beauty / Pet Food / Products (https); si no, null. */
    private static final java.util.regex.Pattern IMAGEN_OK = java.util.regex.Pattern.compile(
            "^https://[a-z0-9-]+(\\.[a-z0-9-]+)*\\.(openfoodfacts|openbeautyfacts|openpetfoodfacts|openproductsfacts)\\.org/\\S{1,400}$");

    static String imagenValida(String url) {
        String u = url == null ? "" : url.trim();
        return IMAGEN_OK.matcher(u).matches() ? u : null;
    }

    private static String limpiarCodigo(String c) {
        return c == null ? "" : c.trim().replaceAll("\\s+", "");
    }

    private static String celda(String[] c, int i) { return i >= 0 && i < c.length ? c[i] : ""; }
    private static String nz(String s) { return s == null ? "" : s; }
    private static String texto(Object o) { return o == null ? "" : String.valueOf(o); }

    private static String primero(String... valores) {
        for (String v : valores) if (v != null && !v.isBlank()) return v.trim();
        return "";
    }

    private static String recortar(String s, int max) {
        String t = s == null ? "" : s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static Double numero(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        if (o instanceof Number n) return n.doubleValue();
        try { return Double.parseDouble(String.valueOf(o).trim().replace(",", ".")); }
        catch (NumberFormatException e) { throw new NegocioException("\"" + o + "\" no es un número válido."); }
    }
}
