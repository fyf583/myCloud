package com.fyf.dto;

import lombok.Data;

/**
 * 修改个人信息请求：目前只支持个人介绍（bio）
 */
@Data
public class ProfileDTO {
    private String bio;
}
