package io.github.rosasdev.orderintake.customer;

import java.util.List;
import java.util.Optional;

import org.springframework.data.repository.Repository;

/**
 * Extends {@link Repository} rather than {@code JpaRepository} for the same reason as the
 * other repositories: no delete method is exposed, because a customer with reservations is
 * part of the record and deleting one would erase that history.
 */
public interface CustomerRepository extends Repository<Customer, Long> {

	Customer save(Customer customer);

	Optional<Customer> findById(Long id);

	List<Customer> findAll();

}
