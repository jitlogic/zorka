package feign;

/** Test stub named as OpenFeign's response. */
public class Response {

    private final int status;

    public Response(int status) {
        this.status = status;
    }

    public int status() {
        return status;
    }
}
