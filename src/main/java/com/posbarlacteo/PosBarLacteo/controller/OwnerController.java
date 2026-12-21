package com.posbarlacteo.PosBarLacteo.controller;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import org.springframework.web.multipart.MultipartFile;

import com.posbarlacteo.PosBarLacteo.service.CatalogoService;
import com.posbarlacteo.PosBarLacteo.service.ErroresRecientes;
import com.posbarlacteo.PosBarLacteo.service.OwnerPanelService;
import com.posbarlacteo.PosBarLacteo.service.PropuestaCatalogoService;
import com.posbarlacteo.PosBarLacteo.service.SaludServidorService;

/** API del panel del dueño de KIPIPOS. Protegida por OWNER_API_TOKEN (ver OwnerSecurityConfig). */
@RestController
@RequestMapping("/api/owner")
public class OwnerController {

    private final OwnerPanelService panel;
    private final SaludServidorService salud;
    private final CatalogoService catalogo;
    private final PropuestaCatalogoService propuestas;

    public OwnerController(OwnerPanelService panel, SaludServidorService salud, CatalogoService catalogo,
                           PropuestaCatalogoService propuestas) {
        this.propuestas = propuestas;
        this.panel = panel;
        this.salud = salud;
        this.catalogo = catalogo;
    }

    /** Carga el catálogo global desde el TSV generado por scripts/filtrar_off_chile.py (codigo, nombre, marca, cantidad, categoria). */
    @PostMapping("/catalogo/importar")
    public Map<String, Object> importarCatalogo(@RequestParam("archivo") MultipartFile archivo) throws java.io.IOException {
        return catalogo.importarTsv(archivo.getInputStream());
    }

    // --- Propuestas de catálogo (productos creados por varias empresas con el mismo código) ---

    @GetMapping("/catalogo/propuestas")
    public Map<String, Object> propuestas(@RequestParam(required = false) String estado) {
        return propuestas.listar(estado);
    }

    @GetMapping("/catalogo/propuestas/{codigo}")
    public Map<String, Object> propuesta(@PathVariable String codigo) {
        return propuestas.detalle(codigo);
    }

    @PostMapping("/catalogo/propuestas/{codigo}/aprobar")
    public Map<String, Object> aprobarPropuesta(@PathVariable String codigo, @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> r = propuestas.aprobar(codigo, body == null ? Map.of() : body);
        catalogo.olvidarNoEncontrado(codigo); // Open Food Facts no lo conocía: que el POS ya no use esa respuesta
        return r;
    }

    @PostMapping("/catalogo/propuestas/{codigo}/descartar")
    public Map<String, Object> descartarPropuesta(@PathVariable String codigo) {
        return propuestas.descartar(codigo);
    }

    // --- Edición del catálogo global ---

    @GetMapping("/catalogo/buscar")
    public Map<String, Object> buscarCatalogo(@RequestParam(defaultValue = "") String q) {
        return catalogo.adminBuscar(q);
    }

    @PutMapping("/catalogo/{codigo}")
    public Map<String, Object> editarCatalogo(@PathVariable String codigo, @RequestBody Map<String, Object> body) {
        return catalogo.adminEditar(codigo, body);
    }

    @DeleteMapping("/catalogo/{codigo}")
    public Map<String, Object> eliminarCatalogo(@PathVariable String codigo) {
        return catalogo.adminEliminar(codigo);
    }

    /** Estado en vivo del servidor: liviano, pensado para consultarse cada ~20 s. */
    @GetMapping("/salud")
    public Map<String, Object> salud() {
        return salud.estado();
    }

    @GetMapping("/resumen")
    public Map<String, Object> resumen() {
        return panel.resumen();
    }

    @GetMapping("/empresas")
    public List<Map<String, Object>> empresas() {
        return panel.empresas();
    }

    @GetMapping("/empresas/{id}")
    public Map<String, Object> detalle(@PathVariable Long id) {
        return panel.detalle(id);
    }

    @PostMapping("/empresas/{id}/suspender")
    public Map<String, Object> suspender(@PathVariable Long id, @RequestBody Map<String, String> body) {
        return panel.suspender(id, body == null ? null : body.get("motivo"));
    }

    @PostMapping("/empresas/{id}/reactivar")
    public Map<String, Object> reactivar(@PathVariable Long id) {
        return panel.reactivar(id);
    }

    @PostMapping("/empresas/{id}/sincronizar")
    public Map<String, Object> sincronizar(@PathVariable Long id) {
        return panel.sincronizar(id);
    }

    @GetMapping("/respaldos")
    public Map<String, Object> respaldos(@RequestParam(defaultValue = "30") int max) {
        return panel.respaldos(Math.min(Math.max(max, 1), 100));
    }

    @GetMapping("/errores")
    public List<ErroresRecientes.Entrada> errores(@RequestParam(required = false) String nivel,
                                                  @RequestParam(defaultValue = "100") int max) {
        return panel.errores(nivel, max);
    }
}
