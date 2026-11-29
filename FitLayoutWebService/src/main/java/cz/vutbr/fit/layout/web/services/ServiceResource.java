
package cz.vutbr.fit.layout.web.services;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Map;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.security.PermitAll;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.core.StreamingOutput;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.eclipse.rdf4j.model.Model;

import cz.vutbr.fit.layout.api.ArtifactService;
import cz.vutbr.fit.layout.api.ParametrizedOperation;
import cz.vutbr.fit.layout.api.ServiceException;
import cz.vutbr.fit.layout.api.ServiceManager;
import cz.vutbr.fit.layout.model.Artifact;
import cz.vutbr.fit.layout.model.Page;
import cz.vutbr.fit.layout.rdf.BoxModelBuilder;
import cz.vutbr.fit.layout.rdf.DefaultIRIFactory;
import cz.vutbr.fit.layout.rdf.Serialization;
import cz.vutbr.fit.layout.web.FLConfig;
import cz.vutbr.fit.layout.web.data.ArtifactServiceDescr;
import cz.vutbr.fit.layout.web.data.ResultErrorMessage;
import cz.vutbr.fit.layout.web.data.ServiceParams;

/**
 * Global service listing and invocation. This maintains a global configuration common
 * for all repositories.
 * 
 * @author burgetr
 */
@Path("service")
@Tag(name = "service", description = "Global service discovery and invocation")
public class ServiceResource
{
    private ServiceManager sm;
    
    
    @PostConstruct
    public void init()
    {
        sm = FLConfig.createServiceManager(null);
    }
    
    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @PermitAll
    @Operation(operationId = "getServiceList", summary = "Gets a list of the globally available artifact services.",
            description = "Lists only the services that do not need an artifact repository. Repository-dependent services "
                    + "(FitLayout.TextChunks and FitLayout.Tag.Entities using the taggers configured in the repository, "
                    + "FitLayout.Tag.Examples using the page metadata) are listed and invocable only via /r/{repoId}/service.")
    @APIResponse(responseCode = "200", description = "List of service descriptions",
            content = @Content(schema = @Schema(type = SchemaType.ARRAY, implementation = ArtifactServiceDescr.class)))    
    public Response getServiceList()
    {
        var services = sm.findArtifactSevices().values();
        var result = new ArrayList<ArtifactServiceDescr>();
        for (ArtifactService serv : services)
        {
            result.add(new ArtifactServiceDescr(serv));
        }
        return Response.ok(result).build();
    }
    
    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces({Serialization.JSONLD, Serialization.TURTLE, Serialization.RDFXML, Serialization.NTRIPLES, Serialization.NQUADS})
    @PermitAll
    @Operation(operationId = "invoke", summary = "Invokes a service and returns the resulting artifact")
    @APIResponse(responseCode = "200", description = "The complete artifact data")    
    public Response invoke(@HeaderParam("Accept") String accept, ServiceParams params)
    {
        return invoke(params, accept);
    }

    //===========================================================================================
    
    @GET
    @Path("/config")
    @Produces(MediaType.APPLICATION_JSON)
    @PermitAll
    @Operation(operationId = "getServiceConfig", summary = "Gets the default configuration of an artifact service.")
    @APIResponse(responseCode = "200", description = "Service configuration",
            content = @Content(schema = @Schema(ref = "ServiceParams")))    
    public Response getServiceConfig(@QueryParam("id") String serviceId)
    {
        ParametrizedOperation op = sm.findParmetrizedService(serviceId);
        if (op != null)
        {
            Map<String, Object> p = ServiceManager.getServiceParams(op);
            ServiceParams params = new ServiceParams(serviceId, p);
            return Response.ok(params).build();
        }
        else
        {
            return Response.status(Status.NOT_FOUND).entity(new ResultErrorMessage(ResultErrorMessage.E_NO_SERVICE)).build();
        }
    }
    
    //===========================================================================================
    
    @GET
    @Path("/ping")
    @PermitAll
    @Operation(operationId = "ping", summary = "Returns 'ok'.")
    public String ping()
    {
        return "ok";
    }
    
    //===========================================================================================

    public Response invoke(ServiceParams params, String mimeType)
    {
        ParametrizedOperation op = null;
        if (params.getServiceId() != null)
            op = sm.findParmetrizedService(params.getServiceId());
        
        if (op != null)
        {
            final ArtifactService service = (ArtifactService) op;
            // without a repository, there is no input artifact available: only the services
            // that create a new page (renderers) may be invoked here
            if (service.getConsumes() != null)
            {
                return Response.status(Status.BAD_REQUEST)
                        .type(MediaType.APPLICATION_JSON)
                        .entity(new ResultErrorMessage("The service requires an input artifact; use /r/{repoId}/service instead"))
                        .build();
            }

            try {
                ServiceManager.setServiceParams(op, params.getParams());
                Artifact page = service.process(null);

                if (page instanceof Page)
                {
                    // no RDF repository is used here, create the IRIs using a default factory
                    BoxModelBuilder builder = new BoxModelBuilder(new DefaultIRIFactory());
                    Model graph = builder.createGraph(page);

                    StreamingOutput stream = new StreamingOutput() {
                        @Override
                        public void write(OutputStream os) throws IOException, WebApplicationException {
                            Serialization.modelToStream(graph, os, mimeType);
                        }
                    };

                    return Response.ok(stream).build();
                }
                else if (page == null)
                {
                    return Response.ok().build(); // no artifact produced
                }
                else
                {
                    return Response.status(Status.BAD_REQUEST)
                            .type(MediaType.APPLICATION_JSON)
                            .entity(new ResultErrorMessage("The service does not produce a page; use /r/{repoId}/service instead"))
                            .build();
                }
            } catch (IllegalArgumentException e) {
                return Response.status(Status.BAD_REQUEST)
                        .type(MediaType.APPLICATION_JSON)
                        .entity(new ResultErrorMessage(e.getMessage()))
                        .build();
            } catch (ServiceException e) {
                return Response.serverError()
                        .type(MediaType.APPLICATION_JSON)
                        .entity(new ResultErrorMessage(e.getMessage()))
                        .build();
            }
        }
        else
        {
            return Response.status(Status.NOT_FOUND).entity(new ResultErrorMessage(ResultErrorMessage.E_NO_SERVICE)).build();
        }
    }
    
}
