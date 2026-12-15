package com.EstoqueFacil.EstoqueFacil.controller;

import com.EstoqueFacil.EstoqueFacil.utils.TabSessionSupport;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class LoginController {

    @GetMapping("/")
    public String inicio() {
        return "redirect:/login";
    }

    @GetMapping("/login")
    public String login(HttpServletRequest request, Model model) {
        String tabId = TabSessionSupport.resolveTabId(request);
        if (tabId == null) {
            tabId = TabSessionSupport.generateTabId();
            request.setAttribute(TabSessionSupport.TAB_ATTR, tabId);
        }
        model.addAttribute("tabId", tabId);
        return "login";
    }
}