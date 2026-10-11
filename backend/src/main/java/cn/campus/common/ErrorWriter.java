package cn.campus.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class ErrorWriter {
    private final ObjectMapper json;
    public ErrorWriter(ObjectMapper json) { this.json = json; }
    public void write(HttpServletRequest req, HttpServletResponse res, int status, String code, String message) throws IOException {
        res.setStatus(status);
        res.setContentType("application/json;charset=UTF-8");
        json.writeValue(res.getOutputStream(), new ApiError(code, message, List.of(), (String) req.getAttribute("requestId")));
    }
}
