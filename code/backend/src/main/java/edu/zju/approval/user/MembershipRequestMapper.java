package edu.zju.approval.user;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;

import java.util.Optional;

@Mapper
public interface MembershipRequestMapper {

    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertDepartmentJoin(NewMembershipRequestRow request);

    Optional<MembershipRequestRecord> findPendingDepartmentJoinByUserId(@Param("userId") long userId);

    Optional<MembershipRequestRecord> findLatestDepartmentJoinByUserId(@Param("userId") long userId);
}
