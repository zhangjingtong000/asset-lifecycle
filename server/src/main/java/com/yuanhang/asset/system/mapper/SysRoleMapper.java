package com.yuanhang.asset.system.mapper;

import com.yuanhang.asset.system.entity.SysRole;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface SysRoleMapper {

    List<SysRole> selectAll();

    long count();

    int insert(SysRole role);

    int update(SysRole role);

    int deleteByIds(@Param("ids") List<Long> ids);

    int insertUserRole(@Param("userId") long userId, @Param("roleId") long roleId);

    int insertRoleMenu(@Param("roleId") long roleId, @Param("menuId") long menuId);
}
