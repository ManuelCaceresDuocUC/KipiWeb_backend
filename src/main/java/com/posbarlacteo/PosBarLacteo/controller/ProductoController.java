package com.posbarlacteo.PosBarLacteo.controller;

import com.posbarlacteo.PosBarLacteo.util.Validaciones;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.posbarlacteo.PosBarLacteo.dto.ImportarProductosRequest;
import com.posbarlacteo.PosBarLacteo.dto.RecetaRequestDTO;
import com.posbarlacteo.PosBarLacteo.exception.ConflictoException;
import com.posbarlacteo.PosBarLacteo.exception.NegocioException;
import com.posbarlacteo.PosBarLacteo.exception.RecursoNoEncontradoException;
import com.posbarlacteo.PosBarLacteo.model.Categoria;
import com.posbarlacteo.PosBarLacteo.model.Empresa;
import com.posbarlacteo.PosBarLacteo.model.Producto;
import com.posbarlacteo.PosBarLacteo.model.Receta;
import com.posbarlacteo.PosBarLacteo.repository.CategoriaRepository;
import com.posbarlacteo.PosBarLacteo.repository.EmpresaRepository;
import com.posbarlacteo.PosBarLacteo.repository.ProductoRepository;
import com.posbarlacteo.PosBarLacteo.repository.RecetaRepository;
import com.posbarlacteo.PosBarLacteo.security.AuthPrincipal;
import com.posbarlacteo.PosBarLacteo.security.SecurityUtils;
import com.posbarlacteo.PosBarLacteo.service.CodigoInternoService;
import com.posbarlacteo.PosBarLacteo.service.InventarioService;
import com.posbarlacteo.PosBarLacteo.service.ProductoImportService;
import com.posbarlacteo.PosBarLacteo.service.PropuestaCatalogoService;

/**
 * Catálogo por empresa. Lectura: cualquier usuario autenticado. Escritura: solo ADMIN (SecurityConfig).
 * La empresa siempre sale del token; nunca del cuerpo ni de parámetros.
 */
@RestController
@RequestMapping("/api/productos")
public class ProductoController {

    private static final int TAM_MAX_PAGINA = 2000;

    private final ProductoRepository productoRepository;
    private final RecetaRepository recetaRepository;
    private final CategoriaRepository categoriaRepository;
    private final EmpresaRepository empresaRepository;
    private final InventarioService inventarioService;
    private final CodigoInternoService codigoInterno;
    private final ProductoImportService importService;
    private final PropuestaCatalogoService propuestasCatalogo;

    public ProductoController(ProductoRepository productoRepository, RecetaRepository recetaRepository,
                              CategoriaRepository categoriaRepository, EmpresaRepository empresaRepository,
                              InventarioService inventarioService, CodigoInternoService codigoInterno,
                              ProductoImportService importService, PropuestaCatalogoService propuestasCatalogo) {
        this.propuestasCatalogo = propuestasCatalogo;
        this.productoRepository = productoRepository;
        this.recetaRepository = recetaRepository;
        this.categoriaRepository = categoriaRepository;
        this.empresaRepository = empresaRepository;
        this.inventarioService = inventarioService;
        this.codigoInterno = codigoInterno;
        this.importService = importService;
    }

    /** Carga masiva desde Excel/CSV (solo ADMIN). Con soloValidar=true devuelve la vista previa sin guardar. */
    @PostMapping("/importar")
    public java.util.Map<String, Object> importar(@RequestBody ImportarProductosRequest request) {
        return importService.importar(SecurityUtils.actual(), request);
    }

    /** Asigna código interno (EAN-13) a los productos sin código. Body opcional: {"incluirProvisionales": true}. */
    @PostMapping("/asignar-codigos")
    public java.util.Map<String, Object> asignarCodigos(@RequestBody(required = false) java.util.Map<String, Object> body) {
        boolean incluir = body != null && Boolean.TRUE.equals(body.get("incluirProvisionales"));
        return importService.asignarCodigos(SecurityUtils.actual(), incluir);
    }

    /**
     * Catálogo de la empresa. El campo "stock" de cada producto es el de UNA sucursal: la del usuario,
     * o (solo admin) la indicada en ?sucursalId.
     */
    @GetMapping
    public Page<Producto> obtenerTodos(
            @RequestParam(required = false) Long categoriaId,
            @RequestParam(required = false) Long sucursalId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        AuthPrincipal p = SecurityUtils.actual();
        PageRequest pr = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), TAM_MAX_PAGINA));
        Page<Producto> resultado = categoriaId != null
                ? productoRepository.findByActivoTrueAndCategoriaIdAndEmpresaId(categoriaId, p.empresaId(), pr)
                : productoRepository.findByActivoTrueAndEmpresaId(p.empresaId(), pr);
        completarStock(resultado.getContent(), p, sucursalId);
        return resultado;
    }

    @DeleteMapping("/{id}")
    @Transactional
    public void eliminar(@PathVariable Long id) {
        Producto producto = buscar(id);
        producto.setActivo(false);
        productoRepository.save(producto);
    }

    @PutMapping("/{id}")
    @Transactional
    public Producto actualizar(@PathVariable Long id, @RequestBody Producto body) {
        AuthPrincipal p = SecurityUtils.actual();
        Producto producto = buscar(id);
        String codigo = normalizarCodigo(body.getCodigoBarras());
        if (codigo == null) codigo = codigoInterno.siguiente(p.empresaId()); // un producto siempre queda con código escaneable
        validarCodigoUnico(codigo, p.empresaId(), id);
        validarDatos(body);

        producto.setCodigoBarras(codigo);
        producto.setDescripcion(body.getDescripcion());
        producto.setPrecio(body.getPrecio());
        // El stock NO se edita aquí (evita pisar ventas simultáneas): se usa /api/inventario/movimientos.
        producto.setCosto(body.getCosto());
        producto.setStockCritico(body.getStockCritico());
        producto.setCategoria(resolverCategoria(body.getCategoria(), p.empresaId()));
        producto.setUnidadMedida(body.getUnidadMedida());
        producto.setPesable(Boolean.TRUE.equals(body.getPesable()));
        if (body.getEsInsumo() != null) {
            producto.setEsInsumo(body.getEsInsumo());
        }
        Producto guardado = productoRepository.save(producto);
        completarStock(List.of(guardado), p, null);
        return guardado;
    }

    @PatchMapping("/{id}")
    @Transactional
    public Producto editarParcial(@PathVariable Long id, @RequestBody Producto body) {
        AuthPrincipal p = SecurityUtils.actual();
        Producto producto = buscar(id);

        if (body.getDescripcion() != null) {
            producto.setDescripcion(Validaciones.texto("La descripción", body.getDescripcion(), 2, 150, true));
        }
        if (body.getPrecio() != null) {
            producto.setPrecio(Validaciones.dinero("El precio", body.getPrecio(), true));
        }
        if (body.getCosto() != null) producto.setCosto(Validaciones.costo("El costo", body.getCosto()));
        if (body.getStockCritico() != null) producto.setStockCritico(Validaciones.cantidad("El stock mínimo", body.getStockCritico(), true));
        if (body.getUnidadMedida() != null) producto.setUnidadMedida(body.getUnidadMedida());
        if (body.getPesable() != null) producto.setPesable(body.getPesable());
        if (body.getEsInsumo() != null) producto.setEsInsumo(body.getEsInsumo());

        // Se conserva el comportamiento anterior: enviar categoria null la quita
        producto.setCategoria(resolverCategoria(body.getCategoria(), p.empresaId()));

        if (body.getCodigoBarras() != null) {
            String codigo = normalizarCodigo(body.getCodigoBarras());
            validarCodigoUnico(codigo, p.empresaId(), id);
            producto.setCodigoBarras(codigo);
        }
        Producto guardado = productoRepository.save(producto);
        completarStock(List.of(guardado), p, null);
        return guardado;
    }

    @PostMapping
    @Transactional
    public Producto guardar(@RequestBody Producto body) {
        AuthPrincipal p = SecurityUtils.actual();
        validarDatos(body);
        Empresa empresa = empresaRepository.findById(p.empresaId())
                .orElseThrow(() -> new RecursoNoEncontradoException("Empresa no encontrada."));

        String codigo = normalizarCodigo(body.getCodigoBarras());
        if (codigo == null) codigo = codigoInterno.siguiente(p.empresaId()); // sin código: se le asigna uno interno
        validarCodigoUnico(codigo, p.empresaId(), null);

        body.setId(null);
        body.setEmpresa(empresa);
        body.setActivo(true);
        body.setCodigoBarras(codigo);
        body.setCategoria(resolverCategoria(body.getCategoria(), p.empresaId()));
        double stockInicial = Validaciones.cantidad("El stock inicial", body.getStock(), Boolean.TRUE.equals(body.getPesable()) || !"UN".equals(body.getUnidadMedida()));
        body.setStockLegacy(0.0);
        body.setStock(null);
        Producto guardado = productoRepository.save(body);
        inventarioService.cargarStockInicial(p, guardado, stockInicial);
        // Los códigos internos (prefijo 29) y los inválidos se descartan solos dentro del servicio
        propuestasCatalogo.registrar(p.empresaId(), guardado.getCodigoBarras(), guardado.getDescripcion(),
                guardado.getCategoria() == null ? null : guardado.getCategoria().getNombre());
        completarStock(List.of(guardado), p, null);
        return guardado;
    }

    @PostMapping("/con-receta")
    @Transactional
    public Producto crearProductoConReceta(@RequestBody RecetaRequestDTO request) {
        AuthPrincipal p = SecurityUtils.actual();
        Producto principal = request.getProductoPrincipal();
        if (principal == null) throw new NegocioException("Falta el producto principal.");
        validarDatos(principal);

        Empresa empresa = empresaRepository.findById(p.empresaId())
                .orElseThrow(() -> new RecursoNoEncontradoException("Empresa no encontrada."));

        String codigo = normalizarCodigo(principal.getCodigoBarras());
        if (codigo == null) codigo = codigoInterno.siguiente(p.empresaId());
        validarCodigoUnico(codigo, p.empresaId(), null);

        principal.setId(null);
        principal.setEmpresa(empresa);
        principal.setActivo(true);
        principal.setEsInsumo(false);
        principal.setStockLegacy(0.0);
        principal.setStock(null);
        principal.setCodigoBarras(codigo);
        principal.setCategoria(resolverCategoria(principal.getCategoria(), p.empresaId()));
        if (principal.getUnidadMedida() == null || principal.getUnidadMedida().isBlank()) {
            principal.setUnidadMedida("UN");
        }
        principal.setPesable(Boolean.TRUE.equals(principal.getPesable()));

        // Validar TODOS los insumos antes de guardar nada
        if (request.getIngredientes() != null) {
            for (var item : request.getIngredientes()) {
                if (item.getInsumoId() == null || item.getCantidad() == null || item.getCantidad() <= 0) {
                    throw new NegocioException("Hay un ingrediente con datos inválidos.");
                }
                productoRepository.findByIdAndEmpresaId(item.getInsumoId(), p.empresaId())
                        .orElseThrow(() -> new NegocioException("Insumo no existe: " + item.getInsumoId()));
            }
        }

        Producto nuevo = productoRepository.save(principal);

        if (request.getIngredientes() != null) {
            for (var item : request.getIngredientes()) {
                Receta vinculo = new Receta();
                vinculo.setProductoPrincipal(nuevo);
                vinculo.setInsumo(productoRepository.findByIdAndEmpresaId(item.getInsumoId(), p.empresaId()).get());
                vinculo.setCantidadUsada(item.getCantidad());
                recetaRepository.save(vinculo);
            }
        }
        completarStock(List.of(nuevo), p, null);
        return nuevo;
    }

    // ---------- helpers ----------

    /** Completa Producto.stock con el de la sucursal pedida; sin sucursal asignada, 0. */
    private void completarStock(List<Producto> lista, AuthPrincipal p, Long sucursalSolicitada) {
        if (sucursalSolicitada == null && p.sucursalId() == null) {
            lista.forEach(pr -> pr.setStock(0.0));
            return;
        }
        inventarioService.poblarStock(lista, inventarioService.resolverSucursal(p, sucursalSolicitada));
    }

    private Producto buscar(Long id) {
        return productoRepository.findByIdAndEmpresaId(id, SecurityUtils.actual().empresaId())
                .orElseThrow(() -> new RecursoNoEncontradoException("Producto no encontrado."));
    }

    private String normalizarCodigo(String codigo) {
        return Validaciones.codigoProducto(codigo);
    }

    private void validarCodigoUnico(String codigo, Long empresaId, Long idActual) {
        if (codigo == null) return;
        productoRepository.findByCodigoBarrasAndEmpresaId(codigo, empresaId).ifPresent(existente -> {
            if (!existente.getId().equals(idActual)) {
                throw new ConflictoException("Ya existe un producto con el código: " + codigo);
            }
        });
    }

    private void validarDatos(Producto p) {
        // Se deja el producto ya corregido: descripción sin espacios dobles y montos/cantidades acotados
        p.setDescripcion(Validaciones.texto("La descripción", p.getDescripcion(), 2, 150, true));
        p.setPrecio(Validaciones.dinero("El precio", p.getPrecio(), true));
        if (p.getCosto() != null) p.setCosto(Validaciones.costo("El costo", p.getCosto()));
        if (p.getStockCritico() != null) p.setStockCritico(Validaciones.cantidad("El stock mínimo", p.getStockCritico(), true));
        String um = p.getUnidadMedida() == null ? "UN" : p.getUnidadMedida().trim().toUpperCase();
        if (!java.util.Set.of("UN", "KG", "GR", "LT").contains(um)) {
            throw new NegocioException("La unidad de medida no es válida (UN, KG, GR o LT).");
        }
        p.setUnidadMedida(um);
    }

    /** La categoría debe existir y ser de la misma empresa; null = sin categoría. */
    private Categoria resolverCategoria(Categoria enviada, Long empresaId) {
        if (enviada == null || enviada.getId() == null) return null;
        return categoriaRepository.findByIdAndEmpresaId(enviada.getId(), empresaId)
                .orElseThrow(() -> new NegocioException("La categoría no existe."));
    }
}
