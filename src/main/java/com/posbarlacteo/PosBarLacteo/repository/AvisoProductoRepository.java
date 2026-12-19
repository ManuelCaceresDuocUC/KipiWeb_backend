package com.posbarlacteo.PosBarLacteo.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.posbarlacteo.PosBarLacteo.model.AvisoProducto;

@Repository
public interface AvisoProductoRepository extends JpaRepository<AvisoProducto, Long> {

    List<AvisoProducto> findByEmpresaIdAndEstadoOrderByCreadoEnDesc(Long empresaId, String estado);

    Optional<AvisoProducto> findByIdAndEmpresaId(Long id, Long empresaId);
}
