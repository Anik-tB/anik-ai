package com.aianik.anik.ai.admin.vo;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * Login request VO
 *
 * @author opensnail
 * @date 2025-07-12
 */
@Data
public class LoginRequestVO {
    @NotBlank(message = "Account cannot be empty")
    private String username;
    
    @NotBlank(message = "Password cannot be empty")
    private String password;
}
