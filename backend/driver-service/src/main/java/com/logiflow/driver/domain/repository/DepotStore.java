package com.logiflow.driver.domain.repository;

import com.logiflow.driver.domain.model.Depot;

import java.util.List;
import java.util.Optional;

public interface DepotStore {

    List<Depot> findAll();

    Optional<Depot> find(String code);
}
