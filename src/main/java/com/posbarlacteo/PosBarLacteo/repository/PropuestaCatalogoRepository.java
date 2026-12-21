package com.posbarlacteo.PosBarLacteo.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.posbarlacteo.PosBarLacteo.model.PropuestaCatalogo;

@Repository
public interface PropuestaCatalogoRepository extends JpaRepository<PropuestaCatalogo, String> {
    List<PropuestaCatalogo> findByEstadoOrderByActualizadoDesc(String estado);
    long countByEstado(String estado);
}
