package com.posbarlacteo.PosBarLacteo.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.posbarlacteo.PosBarLacteo.model.Producto;

@Repository
public interface ProductoRepository extends JpaRepository<Producto, Long> {
    
    // ✨ MAGIA CORREGIDA: Quitamos el JOIN FETCH para que MySQL haga la paginación
    // Usamos EntityGraph para traer la categoría y empresa en 1 sola consulta rápida (soluciona el problema N+1)
    @EntityGraph(attributePaths = {"categoria", "empresa"})
    @Query("SELECT p FROM Producto p WHERE p.activo = true AND p.empresa.id = :empresaId")
    Page<Producto> findByActivoTrueAndEmpresaId(@Param("empresaId") Long empresaId, Pageable pageable);
    
    // Verificamos el código de barras pero SOLO dentro de la misma empresa
    Optional<Producto> findByCodigoBarrasAndEmpresaId(String codigoBarras, Long empresaId);
    // Siempre se busca dentro de la empresa del usuario autenticado (aislamiento multi-tenant)
    Optional<Producto> findByIdAndEmpresaId(Long id, Long empresaId);
    
    // Agregamos EntityGraph aquí también para optimizar el filtro por categoría
    @EntityGraph(attributePaths = {"categoria", "empresa"})
    Page<Producto> findByActivoTrueAndCategoriaIdAndEmpresaId(Long categoriaId, Long empresaId, Pageable pageable);

    /** Mayor código interno (EAN-13 que empieza con 29) de la empresa, o null si no tiene. */
    @Query(value = "SELECT MAX(codigo_barras) FROM pos_productos WHERE empresa_id = :empresaId "
                 + "AND codigo_barras REGEXP '^29[0-9]{11}$'", nativeQuery = true)
    String maxCodigoInterno(@Param("empresaId") Long empresaId);

    /** Productos de la empresa (activos o no) con alguno de esos códigos: sirve para cruzar con el catálogo global. */
    List<Producto> findByEmpresaIdAndCodigoBarrasIn(Long empresaId, java.util.Collection<String> codigos);

    List<Producto> findByEmpresaIdAndActivoTrueAndDescripcionIgnoreCase(Long empresaId, String descripcion);

    /** Productos activos sin código (y, si se pide, con código provisional PROV-...). */
    @Query("SELECT p FROM Producto p WHERE p.empresa.id = :empresaId AND p.activo = true AND "
         + "(p.codigoBarras IS NULL OR p.codigoBarras = '' OR (:incluirProv = true AND p.codigoBarras LIKE 'PROV-%')) "
         + "ORDER BY p.id")
    List<Producto> sinCodigo(@Param("empresaId") Long empresaId, @Param("incluirProv") boolean incluirProvisionales);

    @EntityGraph(attributePaths = {"categoria"})
    @Query("SELECT p FROM Producto p WHERE p.empresa.id = :empresaId AND p.activo = true ORDER BY p.descripcion")
    List<Producto> catalogoCompleto(@Param("empresaId") Long empresaId);
}
