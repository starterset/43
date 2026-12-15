package am.mghon._43.catalog;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TagTypeRepository extends JpaRepository<TagType, Long> {
    boolean existsByCode(String code);

    List<TagType> findByLabelEnIsNotNullOrderByCodeAsc();
}
