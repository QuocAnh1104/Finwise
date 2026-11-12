package com.finwise.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Bản deploy gộp: frontend (Vite build) nằm trong classpath:/static.
 * Mọi đường dẫn của React Router (/dashboard, /transactions/...) trả về index.html để trình duyệt tự định tuyến.
 * Không đụng tới /api, /files, Swagger và các file tĩnh có dấu chấm (.js, .css, .svg...).
 */
@Controller
public class SpaController {

    private static final String ROUTE = "{root:^(?!api$|files$|assets$|swagger-ui$|v3$|error$)[^.]*}";

    // Liệt kê theo độ sâu (tối đa 4 đoạn) để mọi đoạn đều không chứa dấu chấm — "/**" sẽ nuốt cả /assets/x.js.
    @GetMapping({"/" + ROUTE,
            "/" + ROUTE + "/" + "{s1:[^.]*}",
            "/" + ROUTE + "/{s1:[^.]*}/{s2:[^.]*}",
            "/" + ROUTE + "/{s1:[^.]*}/{s2:[^.]*}/{s3:[^.]*}"})
    public String route() {
        return "forward:/index.html";
    }
}
