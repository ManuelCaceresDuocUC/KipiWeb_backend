package com.posbarlacteo.PosBarLacteo.controller;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.posbarlacteo.PosBarLacteo.security.SecurityUtils;
import com.posbarlacteo.PosBarLacteo.service.CatalogoService;

/**
 * Catálogo global de productos (solo lectura) cruzado con los productos de la empresa del usuario.
 * Atribución obligatoria en la interfaz: "Contiene datos de Open Food Facts, disponibles bajo la Open Database License".
 */
@RestController
@RequestMapping("/api/catalogo")
public class CatalogoController {

    private final CatalogoService servicio;

    public CatalogoController(CatalogoService servicio) {
        this.servicio = servicio;
    }

    /** Dato del catálogo + producto de MI empresa para ese código (con su precio). */
    @GetMapping("/codigo/{codigo}")
    public Map<String, Object> porCodigo(@PathVariable String codigo) {
        return servicio.porCodigo(SecurityUtils.actual(), codigo);
    }

    /** Búsqueda por nombre/marca o por inicio de código; cada resultado indica si ya está en mi inventario y a qué precio. */
    @GetMapping("/buscar")
    public List<Map<String, Object>> buscar(@RequestParam String q) {
        return servicio.buscar(SecurityUtils.actual(), q);
    }

    /** Foto guardada del producto (pública, con caché larga: es un dato de referencia, no de una empresa). */
    @GetMapping("/imagen/{codigo}")
    public org.springframework.http.ResponseEntity<byte[]> imagen(@PathVariable String codigo) {
        return servicio.imagen(codigo)
                .map(i -> org.springframework.http.ResponseEntity.ok()
                        .contentType(org.springframework.http.MediaType.parseMediaType(i.getTipo()))
                        .cacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofDays(30)).cachePublic())
                        .header("X-Content-Type-Options", "nosniff")
                        .body(i.getDatos()))
                .orElseGet(() -> org.springframework.http.ResponseEntity.notFound().build());
    }

    /** Agrega a mi inventario un producto del catálogo con MI precio (solo ADMIN). Body: codigo, precio, costo?, stock?, categoria?, descripcion?. */
    @PostMapping("/agregar")
    public Map<String, Object> agregar(@RequestBody Map<String, Object> cuerpo) {
        return servicio.agregarAMiInventario(SecurityUtils.actual(), cuerpo);
    }
}
