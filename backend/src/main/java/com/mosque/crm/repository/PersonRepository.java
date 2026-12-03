package com.mosque.crm.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.mosque.crm.entity.Person;
import com.mosque.crm.enums.PersonStatus;
import jakarta.persistence.LockModeType;

@Repository
public interface PersonRepository extends JpaRepository<Person, Long>, JpaSpecificationExecutor<Person> {

	interface AccountCandidate {
		Long getId();
		String getFirstName();
		String getLastName();
		String getEmail();
		String getPhone();
		String getPhoneSecondary();
		PersonStatus getStatus();
		LocalDate getDateOfDeath();
		boolean getHasAccount();
	}

	@Query("SELECT p.id AS id, p.firstName AS firstName, p.lastName AS lastName, "
			+ "p.email AS email, p.phone AS phone, p.phoneSecondary AS phoneSecondary, "
			+ "p.status AS status, p.dateOfDeath AS dateOfDeath, "
			+ "CASE WHEN ul.id IS NULL THEN false ELSE true END AS hasAccount "
			+ "FROM Person p LEFT JOIN p.userLink ul WHERE p.organizationId = :organizationId "
			+ "ORDER BY p.firstName, p.lastName, p.id")
	List<AccountCandidate> findAccountCandidates(@Param("organizationId") Long organizationId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT p FROM Person p WHERE p.id = :id AND p.organizationId = :organizationId")
	Optional<Person> findForAccountCreation(
			@Param("id") Long id, @Param("organizationId") Long organizationId);

	Optional<Person> findByEmail(String email);

	/** Email is unique across the whole persons table, so conflict checks must not be tenant-scoped. */
	Optional<Person> findByEmailIgnoreCase(String email);

	@Query("SELECT p FROM Person p WHERE p.organizationId = :organizationId AND LOWER(p.email) = LOWER(:email)")
	Optional<Person> findByEmailIgnoreCaseAndOrganizationId(
			@Param("email") String email, @Param("organizationId") Long organizationId);

	@Query("SELECT p FROM Person p WHERE p.organizationId = :organizationId "
			+ "AND p.idNumber IS NOT NULL AND LOWER(p.idNumber) = LOWER(:idNumber)")
	List<Person> findByOrganizationIdAndIdNumberIgnoreCase(
			@Param("organizationId") Long organizationId, @Param("idNumber") String idNumber);

	@Query("SELECT p FROM Person p WHERE p.organizationId = :organizationId AND p.phone = :phone")
	List<Person> findByPhoneAndOrganizationId(
			@Param("phone") String phone, @Param("organizationId") Long organizationId);

	/**
	 * Match a phone number stored in any common notation. Used by the WhatsApp webhook to
	 * attribute an inbound reply to an organisation (best effort, not used for sending).
	 */
	@Query("SELECT p FROM Person p WHERE p.phone IN :candidates")
	List<Person> findByPhoneCandidates(@Param("candidates") java.util.Collection<String> candidates);

	@Query("SELECT p FROM Person p WHERE p.organizationId = :organizationId "
			+ "AND LOWER(p.firstName) = LOWER(:firstName) "
			+ "AND LOWER(p.lastName) = LOWER(:lastName)")
	List<Person> findByOrganizationIdAndFirstNameAndLastNameIgnoreCase(
			@Param("organizationId") Long organizationId,
			@Param("firstName") String firstName,
			@Param("lastName") String lastName);

	/**
	 * Returns a list of gender and count of persons for each gender.
	 */
	@Query("SELECT p.gender, COUNT(p) FROM Person p GROUP BY p.gender")
	List<Object[]> countByGender();

	/**
	 * Returns a list of age bucket label and count of persons in each bucket.
	 * Buckets: 0-12, 13-17, 18-35, 36-59, 60+
	 */
	@Query("SELECT " + "CASE " + " WHEN p.dateOfBirth IS NULL THEN 'Unknown' "
			+ " WHEN TIMESTAMPDIFF(YEAR, p.dateOfBirth, CURRENT_DATE) BETWEEN 0 AND 12 THEN '0-12' "
			+ " WHEN TIMESTAMPDIFF(YEAR, p.dateOfBirth, CURRENT_DATE) BETWEEN 13 AND 17 THEN '13-17' "
			+ " WHEN TIMESTAMPDIFF(YEAR, p.dateOfBirth, CURRENT_DATE) BETWEEN 18 AND 35 THEN '18-35' "
			+ " WHEN TIMESTAMPDIFF(YEAR, p.dateOfBirth, CURRENT_DATE) BETWEEN 36 AND 59 THEN '36-59' "
			+ " ELSE '60+' END, " + "COUNT(p) " + "FROM Person p " + "GROUP BY 1")
	List<Object[]> countByAgeBucket();

	boolean existsByEmail(String email);

	List<Person> findByStatus(PersonStatus status);

	Optional<Person> findByFirstNameAndLastName(@Param("firstName") String firstName,
			@Param("lastName") String lastName);

	@Query("SELECT p FROM Person p WHERE " + "LOWER(p.firstName) LIKE LOWER(CONCAT('%', :keyword, '%')) OR "
			+ "LOWER(p.lastName) LIKE LOWER(CONCAT('%', :keyword, '%')) OR "
			+ "LOWER(p.email) LIKE LOWER(CONCAT('%', :keyword, '%'))")
	List<Person> searchPersons(@Param("keyword") String keyword);

	Optional<Person> findByFirstNameAndLastNameAndDateOfBirth(@Param("firstName") String firstName,
			@Param("lastName") String lastName, @Param("dateOfBirth") LocalDate dateOfBirth);

	@Query("SELECT p FROM Person p WHERE p.status = 'ACTIVE'")
	List<Person> findAllActivePersons();

	@Query("SELECT p FROM Person p " + "LEFT JOIN FETCH p.memberships m " + "WHERE m.status = 'ACTIVE' OR m IS NULL")
	List<Person> findAllWithActiveMemberships();


	/**
	 * Returns a list of age bucket, gender, and count of persons in each bucket by gender.
	 * Buckets: 0-12, 13-17, 18-35, 36-59, 60+
	 */
	@Query("SELECT "
		+ "CASE "
		+ " WHEN p.dateOfBirth IS NULL THEN 'Unknown' "
		+ " WHEN TIMESTAMPDIFF(YEAR, p.dateOfBirth, CURRENT_DATE) BETWEEN 0 AND 12 THEN '0-12' "
		+ " WHEN TIMESTAMPDIFF(YEAR, p.dateOfBirth, CURRENT_DATE) BETWEEN 13 AND 17 THEN '13-17' "
		+ " WHEN TIMESTAMPDIFF(YEAR, p.dateOfBirth, CURRENT_DATE) BETWEEN 18 AND 35 THEN '18-35' "
		+ " WHEN TIMESTAMPDIFF(YEAR, p.dateOfBirth, CURRENT_DATE) BETWEEN 36 AND 59 THEN '36-59' "
		+ " ELSE '60+' END, "
		+ "p.gender, "
		+ "COUNT(p) "
		+ "FROM Person p "
		+ "GROUP BY 1, 2")
	List<Object[]> countByAgeBucketAndGender();

	boolean existsByHash(String hash);

	Optional<Person> findByHash(String hash);

	/**
	 * Fetch all persons with their associations eagerly loaded to avoid N+1 queries.
	 * Loads userLink->user->roles and gedcomLink->gedcomIndividual in a single query.
	 * Memberships are loaded via a separate batch query (see findPersonIdsWithActiveMembership).
	 */
	@Query("SELECT DISTINCT p FROM Person p "
		+ "LEFT JOIN FETCH p.userLink ul "
		+ "LEFT JOIN FETCH ul.user u "
		+ "LEFT JOIN FETCH u.roles "
		+ "LEFT JOIN FETCH p.gedcomLink gl "
		+ "LEFT JOIN FETCH gl.gedcomIndividual")
	List<Person> findAllWithAssociations();

	/**
	 * Fetch all persons with their associations eagerly loaded, with sorting.
	 * Note: Cannot use Sort parameter with JOIN FETCH, so sorting is done in-memory.
	 */
	@Query("SELECT DISTINCT p FROM Person p "
		+ "LEFT JOIN FETCH p.userLink ul "
		+ "LEFT JOIN FETCH ul.user u "
		+ "LEFT JOIN FETCH u.roles "
		+ "LEFT JOIN FETCH p.gedcomLink gl "
		+ "LEFT JOIN FETCH gl.gedcomIndividual")
	List<Person> findAllWithAssociationsUnsorted();

	/**
	 * Count active persons (lightweight - no entity loading).
	 */
	@Query("SELECT COUNT(p) FROM Person p WHERE p.status = 'ACTIVE'")
	long countActivePersons();

	/**
	 * Count all persons (lightweight).
	 */
	@Query("SELECT COUNT(p) FROM Person p")
	long countAllPersons();

	/**
	 * Paginated search with optional search term.
	 * Searches across firstName, lastName, and email (case-insensitive).
	 */
	@Query("SELECT p FROM Person p WHERE "
		+ "(:search IS NULL OR :search = '' OR "
		+ "LOWER(p.firstName) LIKE LOWER(CONCAT('%', :search, '%')) OR "
		+ "LOWER(p.lastName) LIKE LOWER(CONCAT('%', :search, '%')) OR "
		+ "LOWER(p.email) LIKE LOWER(CONCAT('%', :search, '%')))")
	Page<Person> findPagedWithSearch(@Param("search") String search, Pageable pageable);

	/**
	 * Count for paginated search.
	 */
	@Query("SELECT COUNT(p) FROM Person p WHERE "
		+ "(:search IS NULL OR :search = '' OR "
		+ "LOWER(p.firstName) LIKE LOWER(CONCAT('%', :search, '%')) OR "
		+ "LOWER(p.lastName) LIKE LOWER(CONCAT('%', :search, '%')) OR "
		+ "LOWER(p.email) LIKE LOWER(CONCAT('%', :search, '%')))")
	long countWithSearch(@Param("search") String search);

	/**
	 * Fetch persons by IDs with associations eagerly loaded (for paginated results).
	 */
	@Query("SELECT DISTINCT p FROM Person p "
		+ "LEFT JOIN FETCH p.userLink ul "
		+ "LEFT JOIN FETCH ul.user u "
		+ "LEFT JOIN FETCH u.roles "
		+ "LEFT JOIN FETCH p.gedcomLink gl "
		+ "LEFT JOIN FETCH gl.gedcomIndividual "
		+ "WHERE p.id IN :ids")
	List<Person> findByIdsWithAssociations(@Param("ids") List<Long> ids);

}
