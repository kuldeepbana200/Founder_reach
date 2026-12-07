package com.proofr.founderreach;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class SpaController {
    @GetMapping("/reset-password")
    public String resetPassword() {
        return "forward:/index.html";
    }
}
