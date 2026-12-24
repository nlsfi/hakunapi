package fi.nls.hakunapi.simple.servlet.jakarta;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.ext.ExceptionMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class CatchAllExceptionMapper implements ExceptionMapper<Exception> {
    
    private static final Logger LOG = LoggerFactory.getLogger(CatchAllExceptionMapper.class);

    @Override
    public Response toResponse(Exception exception) {
        LOG.error("Exception occured", exception);
        Response failure = ResponseUtil.failure(exception);
        // The message of any other exception may have what is only for the log
        return exception instanceof WebApplicationException && failure.getStatus() == Status.INTERNAL_SERVER_ERROR.getStatusCode()
                ? ResponseUtil.exception(Status.INTERNAL_SERVER_ERROR, exception.getMessage())
                : failure;
    }

}
