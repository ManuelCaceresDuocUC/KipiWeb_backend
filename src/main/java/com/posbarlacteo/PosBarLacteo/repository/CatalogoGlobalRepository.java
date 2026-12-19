package com.posbarlacteo.PosBarLacteo.repository;

import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.posbarlacteo.PosBarLacteo.model.CatalogoGlobal;

@Repository
public interface CatalogoGlobalRepository extends JpaRepository<CatalogoGlobal, String> {

    @Query("SELECT c FROM CatalogoGlobal c WHERE LOWER(c.nombre) LIKE LOWER(CONCAT('%', :q, '%')) "
         + "OR LOWER(COALESCE(c.marca, '')) LIKE LOWER(CONCAT('%', :q, '%')) ORDER BY c.nombre")
    List<CatalogoGlobal> buscar(@Param("q") String q, Pageable pageable);

    List<CatalogoGlobal> findByCodigoBarrasStartingWith(String prefijo, Pageable pageable);
}
