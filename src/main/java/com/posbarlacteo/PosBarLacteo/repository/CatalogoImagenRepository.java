package com.posbarlacteo.PosBarLacteo.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.posbarlacteo.PosBarLacteo.model.CatalogoImagen;

@Repository
public interface CatalogoImagenRepository extends JpaRepository<CatalogoImagen, String> {
}
