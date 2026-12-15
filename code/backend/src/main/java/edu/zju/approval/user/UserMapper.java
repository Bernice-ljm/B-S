package edu.zju.approval.user;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;

import java.util.Optional;

@Mapper
public interface UserMapper {

    Optional<UserRecord> findById(@Param("id") long id);

    Optional<UserRecord> findByUsername(@Param("username") String username);

    boolean existsByUsername(@Param("username") String username);

    boolean existsByEmail(@Param("email") String email, @Param("excludeUserId") Long excludeUserId);

    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(NewUserRow user);

    int updateProfile(@Param("id") long id,
                      @Param("fullName") String fullName,
                      @Param("email") String email);
}
