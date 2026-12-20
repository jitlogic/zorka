package javax.servlet.http;

/** Test stub of the servlet API: the response type of Spring's {@code DispatcherServlet} methods. */
public interface HttpServletResponse extends javax.servlet.ServletResponse {

    int getStatus();

    void setStatus(int status);
}
