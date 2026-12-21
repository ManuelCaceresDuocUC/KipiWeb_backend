package com.posbarlacteo.PosBarLacteo.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.posbarlacteo.PosBarLacteo.model.PropuestaCatalogoVoto;

@Repository
public interface PropuestaCatalogoVotoRepository extends JpaRepository<PropuestaCatalogoVoto, Long> {
    List<PropuestaCatalogoVoto> findByCodigoBarrasOrderByCreadoDesc(String codigoBarras);
    boolean existsByCodigoBarrasAndEmpresaId(String codigoBarras, Long empresaId);
}
