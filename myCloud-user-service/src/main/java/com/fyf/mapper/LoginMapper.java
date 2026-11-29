package com.fyf.mapper;

import com.fyf.entity.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface LoginMapper {
    @Select("select id,username,password from user where username=#{username} and status=1")
    User selectUserByUsername(String username);

    /** 查询当前登录用户的资料（不含密码），供 /user/me 使用 */
    @Select("select id,username,email,status from user where id=#{id} and status=1")
    User selectUserById(Long id);

    int insertUser(User user);
}
