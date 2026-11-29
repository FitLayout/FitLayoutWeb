/**
 * ArtifactResource.java
 *
 * Created on 9.9.2020, 17:48:26 by burgetr
 */
package cz.vutbr.fit.layout.web.services;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;
import jakarta.ws.rs.core.Response.Status;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponses;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Model;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.impl.LinkedHashModel;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.eclipse.rdf4j.repository.RepositoryException;
import org.eclipse.rdf4j.repository.RepositoryResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cz.vutbr.fit.layout.api.ArtifactService;
import cz.vutbr.fit.layout.api.ParametrizedOperation;
import cz.vutbr.fit.layout.api.ServiceException;
import cz.vutbr.fit.layout.api.ServiceManager;
import cz.vutbr.fit.layout.model.AreaTree;
import cz.vutbr.fit.layout.model.Artifact;
import cz.vutbr.fit.layout.model.Page;
import cz.vutbr.fit.layout.ontology.BOX;
import cz.vutbr.fit.layout.rdf.RDFArtifactRepository;
import cz.vutbr.fit.layout.rdf.Serialization;
import cz.vutbr.fit.layout.rdf.StorageException;
import cz.vutbr.fit.layout.rdf.model.RDFArtifact;
import cz.vutbr.fit.layout.web.FLConfig;
import cz.vutbr.fit.layout.web.StreamOutput;
import cz.vutbr.fit.layout.web.data.ResultErrorMessage;
import cz.vutbr.fit.layout.web.data.ResultValue;
import cz.vutbr.fit.layout.web.data.ServiceParams;
import cz.vutbr.fit.layout.web.ejb.StorageService;
import cz.vutbr.fit.layout.web.ejb.UserService;

/**
 * 
 * @author burgetr
 */
@Path("r/{repoId}/artifact")
@Tag(name = "artifact", description = "Artifact operations")
public class ArtifactResource
{
    private static Logger log = LoggerFactory.getLogger(ArtifactResource.class);

    @Inject
    private UserService userService;
    @Inject
    private StorageService storage;
    
    @PathParam("repoId")
    @Parameter(description = "The ID of the artifact repository to use", required = true)
    private String repoId;
    
    /**
     * Retrieves information about a given artifact without its contents.
     * @param mimeType
     * @param iri the artifact IRI or {@code null} for all artifacts
     * @param pageIri the source page artifact iri
     * @return
     */
    private Response serializeArtifactInfo(String iriValue, String pageIri, String mimeType)
    {
        try {
            final RDFArtifactRepository repo = storage.getArtifactRepository(userService.getUser(), repoId);
            if (repo != null)
            {
                Collection<IRI> list;
                if (iriValue == null)
                {
                    if (pageIri == null)
                    {
                        list = repo.getArtifactIRIs();
                    }
                    else
                    {
                        IRI iri = repo.getIriDecoder().decodeIri(pageIri);
                        list = repo.getArtifactIRIs(iri);
                        list.add(iri); //include the page itself
                    }
                }
                else
                {
                    IRI iri = repo.getIriDecoder().decodeIri(iriValue);
                    list = new ArrayList<>(1);
                    list.add(iri);
                }
                Model graph = getArtifactModel(repo, list);
                StreamingOutput stream = new StreamingOutput() {
                    @Override
                    public void write(OutputStream os) throws IOException, WebApplicationException {
                        Serialization.modelToStream(graph, os, mimeType);
                    }
                };
                return Response.ok(stream)
                        .type(mimeType)
                        .build();
            }
            else
            {
                return Response.status(Status.NOT_FOUND)
                        .type(MediaType.APPLICATION_JSON)
                        .entity(new ResultErrorMessage(ResultErrorMessage.E_NO_REPO))
                        .build();
            }
        } catch (IllegalArgumentException e) {
            return Response.status(Status.BAD_REQUEST)
                    .type(MediaType.APPLICATION_JSON)
                    .entity(new ResultErrorMessage(e.getMessage()))
                    .build();
        } catch (RepositoryException | ServiceException e) {
            return Response.serverError()
                    .type(MediaType.APPLICATION_JSON)
                    .entity(new ResultErrorMessage(e.getMessage()))
                    .build();
        }
    }
    
    @GET
    @Path("/")
    @Produces({Serialization.JSONLD, Serialization.TURTLE, Serialization.RDFXML, Serialization.NTRIPLES, Serialization.NQUADS})
    @PermitAll
    @Operation(operationId = "getArtifactsInfo", summary = "Retrieves information about all artifacts in the repository (artifact contents not included).")
    @APIResponses(value = {
            @APIResponse(responseCode = "200-JSONLD", description = "The artifacts RDF description serialized in JSON-LD", 
                    content = @Content(mediaType = Serialization.JSONLD)),    
            @APIResponse(responseCode = "200-TURTLE", description = "The artifacts RDF description serialized in TURTLE",
                    content = @Content(mediaType = Serialization.TURTLE)),   
            @APIResponse(responseCode = "200-RDFXML", description = "The artifacts RDF description serialized in RDF/XML",
                    content = @Content(mediaType = Serialization.RDFXML)),
            @APIResponse(responseCode = "200-NTRIPLES", description = "The artifacts RDF description serialized in N-TRIPLES",
                    content = @Content(mediaType = Serialization.NTRIPLES)),
            @APIResponse(responseCode = "200-NQUADS", description = "The artifacts RDF description serialized in N-QUADS",
                    content = @Content(mediaType = Serialization.NQUADS)),
            @APIResponse(responseCode = "400", description = "Invalid service parametres",
                content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(ref = "ResultErrorMessage"))),
            @APIResponse(responseCode = "404", description = "Repository with the given ID not found or could not be serialized",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(ref = "ResultErrorMessage")))
        })
    public Response getArtifactsInfo(@QueryParam("page") String pageIri, @HeaderParam("Accept") String accept)
    {
        return serializeArtifactInfo(null, pageIri, accept);
    }
    
    @GET
    @Path("/list")
    @Produces(MediaType.APPLICATION_JSON)
    @PermitAll
    @Operation(operationId = "listArtifacts", summary = "Gets a list of artifact IRIs.")
    @APIResponse(responseCode = "200", description = "List of artifact IRIs",
            content = @Content(schema = @Schema(type = SchemaType.ARRAY, implementation = String.class)))    
    @APIResponse(responseCode = "404", description = "Repository with the given ID not found",
            content = @Content(schema = @Schema(ref = "ResultErrorMessage")))    
    public Response listArtifacts(@QueryParam("page") String pageIri)
    {
        try {
            final RDFArtifactRepository repo = storage.getArtifactRepository(userService.getUser(), repoId);
            if (repo != null)
            {
                Collection<IRI> list;
                if (pageIri == null)
                {
                    list = repo.getArtifactIRIs();
                }
                else
                {
                    IRI iri = repo.getIriDecoder().decodeIri(pageIri);
                    list = repo.getArtifactIRIs(iri);
                    list.add(iri); //include the page itself
                }
                List<String> stringList = list.stream().map(Object::toString).collect(Collectors.toList());
                return Response.ok(stringList).build();
            }
            else
            {
                return Response.status(Status.NOT_FOUND)
                        .type(MediaType.APPLICATION_JSON)
                        .entity(new ResultErrorMessage(ResultErrorMessage.E_NO_REPO))
                        .build();
            }
        } catch (RepositoryException | ServiceException e) {
            return Response.serverError().entity(new ResultErrorMessage(e.getMessage())).build();
        }
    }
    
    @POST
    @Path("/create")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @PermitAll
    @Operation(operationId = "createArtifact", summary = "Creates a new artifact by invoking a service.")
    @APIResponse(responseCode = "200", description = "The IRI of the new artifact created",
            content = @Content(schema = @Schema(ref = "ResultValue")))    
    @APIResponse(responseCode = "400", description = "Invalid service parametres",
            content = @Content(schema = @Schema(ref = "ResultErrorMessage")))    
    @APIResponse(responseCode = "404", description = "Repository or service with the given ID not found",
            content = @Content(schema = @Schema(ref = "ResultErrorMessage")))    
    public Response createArtifact(ServiceParams params)
    {
        try {
            final RDFArtifactRepository repo = storage.getArtifactRepository(userService.getUser(), repoId);
            if (repo != null)
            {
                ServiceManager sm = FLConfig.createServiceManager(repo);
                ParametrizedOperation op = null;
                if (params.getServiceId() != null)
                    op = sm.findParmetrizedService(params.getServiceId());
                if (op != null)
                {
                    try {
                        checkStorageReady();
                        
                        //read the source artifact
                        Artifact sourceArtifact = null;
                        IRI sourceArtifactIri = null;
                        if (params.getParentIri() != null)
                            sourceArtifactIri = repo.getIriDecoder().decodeIri(params.getParentIri());
                        if (sourceArtifactIri != null)
                            sourceArtifact = repo.getArtifact(sourceArtifactIri); 
                        
                        //invoke the service
                        ServiceManager.setServiceParams(op, params.getParams());
                        Artifact newArtifact = ((ArtifactService) op).process(sourceArtifact);
                        if (newArtifact != null)
                        {
                            repo.addArtifact(newArtifact);
                            return Response.ok(new ResultValue(String.valueOf(newArtifact.getIri()))).build();
                        }
                        else
                        {
                            return Response.ok(new ResultValue(null)).build(); // no new artifact created
                        }
                    } catch (IllegalArgumentException e) {
                        e.printStackTrace();
                        return Response.status(Status.BAD_REQUEST).entity(new ResultErrorMessage(e.getMessage())).build();
                    } catch (RepositoryException | StorageException | ServiceException e) {
                        return Response.serverError().entity(new ResultErrorMessage(e.getMessage())).build();
                    }
                }
                else
                {
                    return Response.status(Status.NOT_FOUND).entity(new ResultErrorMessage(ResultErrorMessage.E_NO_SERVICE)).build();
                }
            }
            else
            {
                return Response.status(Status.NOT_FOUND)
                        .type(MediaType.APPLICATION_JSON)
                        .entity(new ResultErrorMessage(ResultErrorMessage.E_NO_REPO))
                        .build();
            }
        } catch (IllegalArgumentException e) {
            return Response.status(Status.BAD_REQUEST)
                    .type(MediaType.APPLICATION_JSON)
                    .entity(new ResultErrorMessage(e.getMessage()))
                    .build();
        } catch (RepositoryException | StorageException | ServiceException e) {
            return Response.serverError()
                    .type(MediaType.APPLICATION_JSON)
                    .entity(new ResultErrorMessage(e.getMessage()))
                    .build();
        }
    }

    /**
     * Serializes the artifact RDF model as obtained from the repository (without constructing
     * the java representation if the artifact). 
     * @param iriValue
     * @param mimeType
     * @return
     */
    private Response serializeArtifactModel(String iriValue, String mimeType)
    {
        try {
            final RDFArtifactRepository repo = storage.getArtifactRepository(userService.getUser(), repoId);
            if (repo != null)
            {
                IRI iri = repo.getIriDecoder().decodeIri(iriValue);
                Model graph = repo.getArtifactModel(iri);
                if (!graph.isEmpty())
                {
                    StreamingOutput stream = new StreamingOutput() {
                        @Override
                        public void write(OutputStream os) throws IOException, WebApplicationException {
                            Serialization.modelToStream(graph, os, mimeType);
                        }
                    };
                    return Response.ok(stream)
                            .type(mimeType)
                            .build();
                }
                else
                {
                    return Response.status(Status.NOT_FOUND)
                            .type(MediaType.APPLICATION_JSON)
                            .entity(new ResultErrorMessage(ResultErrorMessage.E_NO_ARTIFACT + ": " + String.valueOf(iri)))
                            .build();
                }
            }
            else
            {
                return Response.status(Status.NOT_FOUND)
                        .type(MediaType.APPLICATION_JSON)
                        .entity(new ResultErrorMessage(ResultErrorMessage.E_NO_REPO))
                        .build();
            }
        } catch (IllegalArgumentException e) {
            return Response.status(Status.BAD_REQUEST)
                    .type(MediaType.APPLICATION_JSON)
                    .entity(new ResultErrorMessage(e.getMessage()))
                    .build();
        } catch (RepositoryException | StorageException | ServiceException e) {
            return Response.serverError()
                    .type(MediaType.APPLICATION_JSON)
                    .entity(new ResultErrorMessage(e.getMessage()))
                    .build();
        }
    }
    
    /**
     * Serializes the Java representation of the artifact (if available).
     * 
     * @param iriValue
     * @param mimeType
     * @return
     */
    private Response serializeArtifact(String iriValue, String mimeType)
    {
        try {
            final RDFArtifactRepository repo = storage.getArtifactRepository(userService.getUser(), repoId);
            if (repo != null)
            {
                IRI iri = repo.getIriDecoder().decodeIri(iriValue);
                Artifact a = repo.getArtifact(iri);
                if (a != null)
                {
                    if (a instanceof Page)
                    {
                        StreamingOutput stream = new StreamingOutput() {
                            @Override
                            public void write(OutputStream os) throws IOException, WebApplicationException {
                                StreamOutput.pageToStream((Page) a, os, mimeType);
                            }
                        };
                        return Response.ok(stream)
                                .type(mimeType)
                                .build();
                    }
                    else if (a instanceof AreaTree)
                    {
                        Artifact p = repo.getArtifact(((AreaTree) a).getPageIri());
                        if (p != null && p instanceof Page)
                        {
                            StreamingOutput stream = new StreamingOutput() {
                                @Override
                                public void write(OutputStream os) throws IOException, WebApplicationException {
                                    StreamOutput.areaTreeToStream((AreaTree) a, (Page) p, os, mimeType);
                                }
                            };
                            return Response.ok(stream)
                                    .type(mimeType)
                                    .build();
                        }
                        else
                        {
                            return Response.status(Status.NOT_FOUND)
                                    .type(MediaType.APPLICATION_JSON)
                                    .entity(new ResultErrorMessage(ResultErrorMessage.E_NO_ARTIFACT + " (missing source page): " + String.valueOf(iri)))
                                    .build();
                        }
                    }
                    else
                    {
                        return Response.status(Status.NOT_FOUND)
                                .type(MediaType.APPLICATION_JSON)
                                .entity(new ResultErrorMessage(ResultErrorMessage.E_NO_ARTIFACT + " (or couldn't be serialized): " + String.valueOf(iri)))
                                .build();
                    }
                }
                else
                {
                    return Response.status(Status.NOT_FOUND)
                            .type(MediaType.APPLICATION_JSON)
                            .entity(new ResultErrorMessage(ResultErrorMessage.E_NO_ARTIFACT + ": " + String.valueOf(iri)))
                            .build();
                }
            }
            else
            {
                return Response.status(Status.NOT_FOUND)
                        .type(MediaType.APPLICATION_JSON)
                        .entity(new ResultErrorMessage(ResultErrorMessage.E_NO_REPO))
                        .build();
            }
        } catch (IllegalArgumentException e) {
            return Response.status(Status.BAD_REQUEST)
                    .type(MediaType.APPLICATION_JSON)
                    .entity(new ResultErrorMessage(e.getMessage()))
                    .build();
        } catch (RepositoryException | ServiceException e) {
            return Response.serverError()
                    .type(MediaType.APPLICATION_JSON)
                    .entity(new ResultErrorMessage(e.getMessage()))
                    .build();
        }
    }
    
    @GET
    @Path("/item/{iri}")
    @Produces({Serialization.JSONLD, Serialization.TURTLE, Serialization.RDFXML,
        Serialization.NTRIPLES, Serialization.NQUADS,
        MediaType.TEXT_XML, MediaType.TEXT_HTML, "image/png"})
    @PermitAll
    @Operation(operationId = "getArtifact", summary = "Gets a complete artifact including its contents identified by its IRI")
    @APIResponses(value = {
        @APIResponse(responseCode = "200-JSONLD", description = "The complete artifact RDF description serialized in JSON-LD", 
                content = @Content(mediaType = Serialization.JSONLD)),    
        @APIResponse(responseCode = "200-TURTLE", description = "The complete artifact RDF description serialized in TURTLE",
                content = @Content(mediaType = Serialization.TURTLE)),   
        @APIResponse(responseCode = "200-RDFXML", description = "The complete artifact RDF description serialized in RDF/XML",
                content = @Content(mediaType = Serialization.RDFXML)),
        @APIResponse(responseCode = "200-NTRIPLES", description = "The complete artifact RDF description serialized in N-TRIPLES",
            content = @Content(mediaType = Serialization.NTRIPLES)),
        @APIResponse(responseCode = "200-NQUADS", description = "The complete artifact RDF description serialized in N-QUADS",
            content = @Content(mediaType = Serialization.NQUADS)),
        @APIResponse(responseCode = "200-XML", description = "The complete artifact serialized in XML",
                content = @Content(mediaType = MediaType.TEXT_XML)),
        @APIResponse(responseCode = "200-HTML", description = "The complete artifact serialized in HTML",
                content = @Content(mediaType = MediaType.TEXT_HTML)),
        @APIResponse(responseCode = "200-PNG", description = "The complete artifact in a PNG image",
                content = @Content(mediaType = "image/png")),   
        @APIResponse(responseCode = "400", description = "Invalid IRI provided",
                content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(ref = "ResultErrorMessage"))),    
        @APIResponse(responseCode = "404", description = "Repository or service with the given ID not found",
                content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(ref = "ResultErrorMessage")))    
    })
    public Response getArtifact(@HeaderParam("Accept") String accept, @PathParam("iri") String iriValue)
    {
        final String mime = (accept == null) ? Serialization.JSONLD : accept;
        if (Serialization.rdfFormats.contains(mime))
            return serializeArtifactModel(iriValue, mime);
        else
            return serializeArtifact(iriValue, mime);
    }
    
    @DELETE
    @Path("/item/{iri}")
    @Produces(MediaType.APPLICATION_JSON)
    @PermitAll
    @Operation(operationId = "deleteArtifact", summary = "Deletes an artifact identified by its IRI")
    @APIResponse(responseCode = "200", description = "Artifact deleted",
            content = @Content(schema = @Schema(ref = "ResultValue")))    
    @APIResponse(responseCode = "404", description = "Repository or artifact with the given ID not found",
            content = @Content(schema = @Schema(ref = "ResultErrorMessage")))    
    public Response removeArtifact(@PathParam("iri") String iriValue)
    {
        try {
            final RDFArtifactRepository repo = storage.getArtifactRepository(userService.getUser(), repoId);
            if (repo != null)
            {
                IRI iri = repo.getIriDecoder().decodeIri(iriValue);
                repo.removeArtifact(iri);
                return Response.ok(new ResultValue(String.valueOf(iri))).build();
            }
            else
            {
                return Response.status(Status.NOT_FOUND)
                        .type(MediaType.APPLICATION_JSON)
                        .entity(new ResultErrorMessage(ResultErrorMessage.E_NO_REPO))
                        .build();
            }
        } catch (IllegalArgumentException e) {
            return Response.status(Status.BAD_REQUEST).entity(new ResultErrorMessage(e.getMessage())).build();
        } catch (RepositoryException | ServiceException e) {
            return Response.serverError().entity(new ResultErrorMessage(e.getMessage())).build();
        }
    }
    
    @GET
    @Path("/refresh/{iri}")
    @Produces(MediaType.APPLICATION_JSON)
    @PermitAll
    @Operation(operationId = "refreshArtifact", summary = "Recomputes the computed artifact properties")
    @APIResponse(responseCode = "200", description = "Artifact recomputed",
            content = @Content(schema = @Schema(ref = "ResultValue")))    
    @APIResponse(responseCode = "404", description = "Repository or artifact with the given ID not found",
            content = @Content(schema = @Schema(ref = "ResultErrorMessage")))    
    public Response refreshArtifact(@PathParam("iri") String iriValue)
    {
        try {
            final RDFArtifactRepository repo = storage.getArtifactRepository(userService.getUser(), repoId);
            if (repo != null)
            {
                IRI iri = repo.getIriDecoder().decodeIri(iriValue);
                // load the artifact
                Artifact art = repo.getArtifact(iri);
                if (art != null)
                {
                    // recompute values
                    if (art instanceof RDFArtifact)
                        ((RDFArtifact) art).recompute();
                    else
                        log.warn("Weird: {} is not an RDFArtifact?!", iri);
                    // replace the artifact
                    repo.replaceArtifact(iri, art);
                    return Response.ok(new ResultValue(String.valueOf(iri))).build();
                }
                else
                {
                    return Response.status(Status.NOT_FOUND)
                            .type(MediaType.APPLICATION_JSON)
                            .entity(new ResultErrorMessage(ResultErrorMessage.E_NO_ARTIFACT))
                            .build();
                }
            }
            else
            {
                return Response.status(Status.NOT_FOUND)
                        .type(MediaType.APPLICATION_JSON)
                        .entity(new ResultErrorMessage(ResultErrorMessage.E_NO_REPO))
                        .build();
            }
        } catch (IllegalArgumentException e) {
            return Response.status(Status.BAD_REQUEST).entity(new ResultErrorMessage(e.getMessage())).build();
        } catch (RepositoryException | ServiceException e) {
            return Response.serverError().entity(new ResultErrorMessage(e.getMessage())).build();
        }
    }
    
    @GET
    @Path("/info/{iri}")
    @Produces({Serialization.JSONLD, Serialization.TURTLE, Serialization.RDFXML, Serialization.NTRIPLES, Serialization.NQUADS})
    @PermitAll
    @Operation(operationId = "getArtifactInfo", summary = "Retrieves information about an artifact identified by its IRI (artifact content not included).")
    @APIResponses(value = {
            @APIResponse(responseCode = "200-JSONLD", description = "The artifact RDF description serialized in JSON-LD", 
                    content = @Content(mediaType = Serialization.JSONLD)),    
            @APIResponse(responseCode = "200-TURTLE", description = "The artifact RDF description serialized in TURTLE",
                    content = @Content(mediaType = Serialization.TURTLE)),   
            @APIResponse(responseCode = "200-RDFXML", description = "The artifact RDF description serialized in RDF/XML",
                    content = @Content(mediaType = Serialization.RDFXML)),
            @APIResponse(responseCode = "200-NTRIPLES", description = "The artifact RDF description serialized in N-TRIPLES",
                    content = @Content(mediaType = Serialization.NTRIPLES)),
            @APIResponse(responseCode = "200-NQUADS", description = "The artifact RDF description serialized in N-QUADS",
                    content = @Content(mediaType = Serialization.NQUADS)),
            @APIResponse(responseCode = "400", description = "Invalid IRI provided",
                content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(ref = "ResultErrorMessage"))),    
            @APIResponse(responseCode = "404", description = "Repository or service with the given ID not found",
                content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(ref = "ResultErrorMessage")))    
        })
    public Response getArtifactInfo(@HeaderParam("Accept") String accept, @PathParam("iri") String iriValue)
    {
        return serializeArtifactInfo(iriValue, null, accept);
    }

    //===========================================================================================
    // Variants of the above endpoints taking the IRI as a query parameter. These allow passing
    // full IRIs that contain slashes: an encoded slash (%2F) is rejected in the URL path.

    @GET
    @Path("/item")
    @Produces({Serialization.JSONLD, Serialization.TURTLE, Serialization.RDFXML,
        Serialization.NTRIPLES, Serialization.NQUADS,
        MediaType.TEXT_XML, MediaType.TEXT_HTML, "image/png"})
    @PermitAll
    @Operation(operationId = "getArtifactByQuery", summary = "Gets a complete artifact including its contents identified by its IRI",
            description = "Same as getArtifact, the artifact IRI is passed as a query parameter.")
    @APIResponse(responseCode = "200", description = "The complete artifact serialized in the requested format")
    @APIResponse(responseCode = "400", description = "Invalid or missing IRI",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(ref = "ResultErrorMessage")))
    @APIResponse(responseCode = "404", description = "Repository or artifact with the given ID not found",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(ref = "ResultErrorMessage")))
    public Response getArtifactByQuery(@HeaderParam("Accept") String accept, @QueryParam("iri") String iriValue)
    {
        if (iriValue == null || iriValue.isBlank())
            return missingIri();
        return getArtifact(accept, iriValue);
    }

    @DELETE
    @Path("/item")
    @Produces(MediaType.APPLICATION_JSON)
    @PermitAll
    @Operation(operationId = "deleteArtifactByQuery", summary = "Deletes an artifact identified by its IRI",
            description = "Same as deleteArtifact, the artifact IRI is passed as a query parameter.")
    @APIResponse(responseCode = "200", description = "Artifact deleted",
            content = @Content(schema = @Schema(ref = "ResultValue")))
    @APIResponse(responseCode = "400", description = "Invalid or missing IRI",
            content = @Content(schema = @Schema(ref = "ResultErrorMessage")))
    @APIResponse(responseCode = "404", description = "Repository or artifact with the given ID not found",
            content = @Content(schema = @Schema(ref = "ResultErrorMessage")))
    public Response removeArtifactByQuery(@QueryParam("iri") String iriValue)
    {
        if (iriValue == null || iriValue.isBlank())
            return missingIri();
        return removeArtifact(iriValue);
    }

    @GET
    @Path("/refresh")
    @Produces(MediaType.APPLICATION_JSON)
    @PermitAll
    @Operation(operationId = "refreshArtifactByQuery", summary = "Recomputes the computed artifact properties",
            description = "Same as refreshArtifact, the artifact IRI is passed as a query parameter.")
    @APIResponse(responseCode = "200", description = "Artifact recomputed",
            content = @Content(schema = @Schema(ref = "ResultValue")))
    @APIResponse(responseCode = "400", description = "Invalid or missing IRI",
            content = @Content(schema = @Schema(ref = "ResultErrorMessage")))
    @APIResponse(responseCode = "404", description = "Repository or artifact with the given ID not found",
            content = @Content(schema = @Schema(ref = "ResultErrorMessage")))
    public Response refreshArtifactByQuery(@QueryParam("iri") String iriValue)
    {
        if (iriValue == null || iriValue.isBlank())
            return missingIri();
        return refreshArtifact(iriValue);
    }

    @GET
    @Path("/info")
    @Produces({Serialization.JSONLD, Serialization.TURTLE, Serialization.RDFXML, Serialization.NTRIPLES, Serialization.NQUADS})
    @PermitAll
    @Operation(operationId = "getArtifactInfoByQuery", summary = "Retrieves information about an artifact identified by its IRI (artifact content not included).",
            description = "Same as getArtifactInfo, the artifact IRI is passed as a query parameter.")
    @APIResponse(responseCode = "200", description = "The artifact RDF description serialized in the requested format")
    @APIResponse(responseCode = "400", description = "Invalid or missing IRI",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(ref = "ResultErrorMessage")))
    @APIResponse(responseCode = "404", description = "Repository with the given ID not found",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(ref = "ResultErrorMessage")))
    public Response getArtifactInfoByQuery(@HeaderParam("Accept") String accept, @QueryParam("iri") String iriValue)
    {
        if (iriValue == null || iriValue.isBlank())
            return missingIri();
        return getArtifactInfo(accept, iriValue);
    }

    private static Response missingIri()
    {
        return Response.status(Status.BAD_REQUEST)
                .type(MediaType.APPLICATION_JSON)
                .entity(new ResultErrorMessage("Missing 'iri' query parameter"))
                .build();
    }

    //@GET
    //@Path("/nextId")
    /*public Response nextArtifactId()
    {
        try {
            checkStorageReady();
            long seq = storage.getStorage().getNextSequenceValue("page");
            return Response.ok(new ResultValue(seq)).build();
        } catch (RepositoryException e) {
            return Response.serverError().entity(new ResultErrorMessage(e.getMessage())).build();
        }
    }*/

    private void checkStorageReady() throws RepositoryException
    {
        if (!storage.isReady())
            throw new RepositoryException("Storage not ready");
    }
    
    private Model getArtifactModel(RDFArtifactRepository repo, Collection<IRI> subjects) throws RepositoryException 
    {
        Model model = new LinkedHashModel();
        try (RepositoryConnection con = repo.getStorage().getConnection())
        {
            for (Resource subject : subjects)
            {
                try (RepositoryResult<Statement> result = con.getStatements(subject, null, null, true)) {
                    while (result.hasNext())
                    {
                        Statement st = result.next();
                        if (!st.getPredicate().equals(BOX.pngImage)) //filter out png images in the model to save space
                            model.add(st);
                    }
                }
            }
        }
        return model;
    }
    
}
