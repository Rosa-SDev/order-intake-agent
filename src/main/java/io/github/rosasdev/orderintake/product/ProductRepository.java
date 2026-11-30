package io.github.rosasdev.orderintake.product;

import java.util.List;
import java.util.Optional;

import org.springframework.data.repository.Repository;

/**
 * Extends {@link Repository} rather than {@code JpaRepository} on purpose: the latter
 * inherits {@code delete} and {@code deleteById}, and a product is deactivated, never
 * deleted. Declaring only the methods we want makes that rule impossible to break by
 * accident instead of relying on discipline.
 */
public interface ProductRepository extends Repository<Product, Long> {

	Product save(Product product);

	Optional<Product> findById(Long id);

	List<Product> findAll();

	List<Product> findByActiveTrue();

}
