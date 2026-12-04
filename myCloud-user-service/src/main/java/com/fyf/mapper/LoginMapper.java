package com.fyf.mapper;

import com.fyf.entity.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface LoginMapper {
    @Select("select id,username,password from user where username=#{username} and status=1")
    User selectUserByUsername(String username);

    /** 查询当前登录用户的资料（不含密码），供 /user/me 使用 */
    @Select("select id,username,email,bio,status from user where id=#{id} and status=1")
    User selectUserById(Long id);

    /** 更新个人介绍（空字符串会存成 null） */
    @Update("update user set bio=#{bio}, update_time=now() where id=#{id} and status=1")
    int updateUserBio(@Param("id") Long id, @Param("bio") String bio);

    /** 修改用户状态（1 正常 / 2 锁定），封号用 */
    @Update("update user set status=#{status}, update_time=now() where id=#{userId}")
    int updateUserStatus(@Param("userId") Long userId, @Param("status") Integer status);

    int insertUser(User user);
}
