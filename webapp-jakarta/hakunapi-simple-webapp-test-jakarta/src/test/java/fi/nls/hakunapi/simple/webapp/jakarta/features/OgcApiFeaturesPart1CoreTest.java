package fi.nls.hakunapi.simple.webapp.jakarta.features;

import static com.jayway.jsonassert.JsonAssert.collectionWithSize;
import static com.jayway.jsonassert.JsonAssert.mapContainingKey;
import static com.jayway.jsonassert.JsonAssert.with;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.either;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.core.Application;

import org.glassfish.jersey.test.JerseyTest;
import org.glassfish.jersey.test.TestProperties;
import org.junit.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;

public class OgcApiFeaturesPart1CoreTest extends JerseyTest {
	private static final Logger LOG = LoggerFactory.getLogger(OgcApiFeaturesPart1CoreTest.class);

	@Override
	protected Application configure() {
		enable(TestProperties.LOG_TRAFFIC);
		enable(TestProperties.DUMP_ENTITY);

		ClassLoader classLoader = getClass().getClassLoader();
		File file = new File(classLoader.getResource("hakuna/hakuna.properties").getFile());

		System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

		final HakunaTestServletContext sc = new HakunaTestServletContext();
		final ServletContextEvent sce = new ServletContextEvent(sc);
		new HakunaContextListener().contextInitialized(sce);

		final Application app = new SimpleFeaturesApplication(sc);

		return app;

	}

	@Test
	public void testLandingPage() {
		final String response = target("/").request().get(String.class);
		LOG.info(response);

		with(response)
				//
				.assertThat("$.title", equalTo("Maastotiedot OGC API Features"));
	}

	@Test
	public void testConformance() {
		final String response = target("/conformance").request().get(String.class);
		LOG.info(response);

		with(response)
				//
				.assertThat("$.conformsTo",
						hasItems(equalTo("http://www.opengis.net/spec/ogcapi-features-1/1.0/conf/core")));
	}

	@Test
	public void testApi() {
		final String response = target("/api").request().get(String.class);
		LOG.info(response);

		with(response)
				//
				.assertThat("$.openapi", equalTo("3.0.1"))
		        .and()
	            .assertThat("$.info.termsOfService", equalTo("Terms of Service"));
		assertFalse(response.contains("exampleSetFlag"));
	}

	@SuppressWarnings("unchecked")
	@Test
	public void testCollections() {
		final String response = target("/collections").request().get(String.class);
		LOG.info(response);

		with(response)
				//
				.assertThat("$.collections[?(@.id == 'aallonmurtaja')]", is(collectionWithSize(equalTo(1))))
				.assertThat("$.collections[?(@.id == 'test_collection')]", is(collectionWithSize(equalTo(1))))
				.assertThat("$.collections[?(@.id == 'should_not_exist')]", is(collectionWithSize(equalTo(0))));
	}

    @Test
    public void testCollectionsOrder() {
        final String response = target("/collections").request().get(String.class);
        LOG.info(response);

        with(response)
                //
                .assertThat("$.collections[0].id", equalTo("test_collection"))
                .assertThat("$.collections[1].id", equalTo("aallonmurtaja"));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void testCollectionsAdditionalLinks() {
        final String response = target("/collections").request().get(String.class);
        LOG.info(response);

        with(response)
                //
                .assertThat("$.links[0].rel", equalTo("self"))
                .assertThat("$.links[?(@.rel == 'describedby')]", is(collectionWithSize(equalTo(1))))
                .assertThat("$.links[?(@.rel == 'describedby')].href",
                        hasItems(equalTo("https://example.org/dataset-metadata")))
                .assertThat("$.links[?(@.rel == 'describedby')].title",
                        hasItems(equalTo("Data set metadata record")))
                .assertThat("$.links[?(@.rel == 'license')].href", hasItems(equalTo("https://example.org/license")))
                .assertThat("$.links[?(@.rel == 'license')].type", hasItems(equalTo("text/html")));

        // The landing page link source must not leak into /collections
        with(response)
                .assertThat("$.links[?(@.href == 'https://example.org/api-metadata')]",
                        is(collectionWithSize(equalTo(0))));

        // Nor must the /collections links leak into the collection entries
        with(response)
                .assertThat("$.collections[*].links[?(@.rel == 'license')]", is(collectionWithSize(equalTo(0))));
    }

    @Test
    public void testLandingPageAdditionalLinks() {
        final String response = target("/").request().get(String.class);
        LOG.info(response);

        with(response)
                //
                .assertThat("$.links[?(@.href == 'https://example.org/api-metadata')]",
                        is(collectionWithSize(equalTo(1))))
                .assertThat("$.links[?(@.href == 'https://example.org/dataset-metadata')]",
                        is(collectionWithSize(equalTo(0))));
    }

	@SuppressWarnings("unchecked")
	@Test
	public void testCollectionsAallonmurtaja() {
		final String response = target("/collections/aallonmurtaja").request().get(String.class);
		LOG.info(response);

		with(response)
				//
				.assertThat("$.id", equalTo("aallonmurtaja"))
				//
				.assertThat("$.title", equalTo("Aallonmurtaja"))

				//
				.assertThat("$.links[?(@.rel == 'items')]", is(collectionWithSize(equalTo(2))))

				//
				.assertThat("$.links[?(@.rel == 'items')].href",
						hasItems("https://localhost/hakuna/collections/aallonmurtaja/items",
								"https://localhost/hakuna/collections/aallonmurtaja/items?f=json"));
	}

    @SuppressWarnings("unchecked")
    @Test
    public void testCollectionsAallonmurtajaWithApiKey() {
        final String response = target("/collections/aallonmurtaja").queryParam("api-key", "12345").request().get(String.class);
        LOG.info(response);

        with(response)
                //
                .assertThat("$.id", equalTo("aallonmurtaja"))
                //
                .assertThat("$.title", equalTo("Aallonmurtaja"))

                //
                .assertThat("$.links[?(@.rel == 'items')]", is(collectionWithSize(equalTo(2))))

                //
                .assertThat("$.links[?(@.rel == 'items')].href",
                        either(
                                hasItems("https://localhost/hakuna/collections/aallonmurtaja/items?api-key=12345",
                                        "https://localhost/hakuna/collections/aallonmurtaja/items?api-key=12345&f=json")
                        ).or(
                                hasItems("https://localhost/hakuna/collections/aallonmurtaja/items?api-key=12345",
                                        "https://localhost/hakuna/collections/aallonmurtaja/items?f=json&api-key=12345")
                        ));
    }

	@Test
	public void testCollectionsAallonmurtajaQueryables() {
		final String response = target("/collections/aallonmurtaja/queryables").request().get(String.class);
		LOG.info(response);

		with(response)
				//
				.assertThat("$['$schema']", equalTo("https://json-schema.org/draft/2020-12/schema"))
				//
				.assertThat("$['$id']", equalTo("https://localhost/hakuna/collections/aallonmurtaja/queryables"))
				//
				.assertThat("$.title", equalTo("Aallonmurtaja"))
				//
				.assertThat("$.type", equalTo("object"))
				//
				.assertThat("$.properties", mapContainingKey(equalTo("mtk_id"))).and()
				//
				.assertThat("$.properties", mapContainingKey(equalTo("kohdeluokka")));

	}

	@Test
	public void testCollectionsAallonmurtajaSchema() {
		final String response = target("/collections/aallonmurtaja/schema").request().get(String.class);
		LOG.info(response);
	}

	@SuppressWarnings("unchecked")
	@Test
	public void testCollectionsAallonmurtajaItems() {
		final String response = target("/collections/aallonmurtaja/items").request().get(String.class);
		LOG.info(response);

		with(response)
				//
				.assertThat("$.numberReturned", equalTo(2)).and()
				//
				.assertThat("$.features[?(@.id == '1')]", collectionWithSize(equalTo(1))).and()
				//
				.assertThat("$.features[0].properties.mtk_id", equalTo("11")).and()
				//
				.assertThat("$.features[0].properties.sijaintitarkkuus", equalTo("4.0")).and()
				//
				.assertThat("$.features[0].properties.kulkutapa", equalTo("11")).and()
				//
				.assertThat("$.features[0].properties.kohderyhma", equalTo("12")).and()
				//
				.assertThat("$.features[0].properties.kohdeluokka", equalTo("13")).and()
				//
				.assertThat("$.features[0].geometry.type", equalTo("Point"));

	}

	@Test
	public void testCollectionsPrimitivesItems() {
		final String response = target("/collections/primitives/items").request().get(String.class);
		LOG.info(response);

		with(response)
				//
				.assertThat("$.numberReturned", equalTo(2)).and()
				//
				// A LONG id is written as a JSON number, not a string
				.assertThat("$.features[0].id", equalTo(1)).and()
				//
				.assertThat("$.features[0].properties.my_int", equalTo(42)).and()
				//
				.assertThat("$.features[0].properties.my_long", equalTo(9876543210L)).and()
				//
				.assertThat("$.features[0].properties.my_float", equalTo(2.5)).and()
				//
				.assertThat("$.features[0].properties.my_double", equalTo(1.5)).and()
				//
				.assertThat("$.features[0].properties.my_boolean", equalTo(true)).and()
				//
				.assertThat("$.features[1].properties.my_int", nullValue()).and()
				//
				.assertThat("$.features[1].properties.my_long", nullValue()).and()
				//
				.assertThat("$.features[1].properties.my_float", nullValue()).and()
				//
				.assertThat("$.features[1].properties.my_double", nullValue()).and()
				//
				.assertThat("$.features[1].properties.my_boolean", nullValue()).and()
				//
				.assertThat("$.features[0].properties.my_required", equalTo(7)).and()
				//
				.assertThat("$.features[1].properties.my_required", equalTo(8));

		assertFalse(response.contains("my_hidden"));
	}

	@Test
	public void testCollectionsPrimitivesItem1() {
		final String response = target("/collections/primitives/items/1").request().get(String.class);
		LOG.info(response);

		with(response)
				//
				.assertThat("$.type", equalTo("Feature")).and()
				//
				.assertThat("$.properties.my_int", equalTo(42)).and()
				//
				.assertThat("$.properties.my_long", equalTo(9876543210L)).and()
				//
				.assertThat("$.properties.my_float", equalTo(2.5)).and()
				//
				.assertThat("$.properties.my_double", equalTo(1.5)).and()
				//
				.assertThat("$.properties.my_boolean", equalTo(true)).and()
				//
				.assertThat("$.properties.my_required", equalTo(7));

		assertFalse(response.contains("my_hidden"));

	}

	@Test
	public void testCollectionsAallonmurtajaItems1() {
		final String response = target("/collections/aallonmurtaja/items/1").request().get(String.class);
		LOG.info(response);

		with(response)
				//
				//
				.assertThat("$.type", equalTo("Feature")).and()
				//
				.assertThat("$.id", is(equalTo("1"))).and()
				//
				.assertThat("$.properties.mtk_id", equalTo("11")).and()
				//
				.assertThat("$.geometry", mapContainingKey(equalTo("type")));

	}

	@Test
	public void testCollectionsAallonmurtajaItems2() {
		final String response = target("/collections/aallonmurtaja/items/2").request().get(String.class);
		LOG.info(response);

		with(response)
				//
				//
				.assertThat("$.type", equalTo("Feature")).and()
				//
				.assertThat("$.id", is(equalTo("2"))).and()
				//
				.assertThat("$.properties.mtk_id", equalTo("22")).and()
				//
				.assertThat("$.geometry", mapContainingKey(equalTo("type")));

	}

    @Test
    public void testConfiguredCrs() {
        jakarta.ws.rs.core.Response r = target("/collections/test_collection/items")
                .queryParam("crs", "http://www.opengis.net/def/crs/EPSG/0/3067")
                .request().get();
        assertEquals(200, r.getStatus());
    }

    @Test
    public void testUnconfiguredCrsIsBadRequest() {
        jakarta.ws.rs.core.Response r = target("/collections/test_collection/items")
                .queryParam("crs", "http://www.opengis.net/def/crs/EPSG/0/3857")
                .request().get();
        assertEquals(400, r.getStatus());
    }

    @Test
    public void testUnconfiguredBboxCrsIsBadRequest() {
        jakarta.ws.rs.core.Response r = target("/collections/test_collection/items")
                .queryParam("bbox-crs", "http://www.opengis.net/def/crs/EPSG/0/3857")
                .queryParam("bbox", "0,0,1,1")
                .request().get();
        assertEquals(400, r.getStatus());
    }

    @Test
    public void testUnconfiguredFilterCrsIsBadRequest() {
        jakarta.ws.rs.core.Response r = target("/collections/test_collection/items")
                .queryParam("filter-crs", "http://www.opengis.net/def/crs/EPSG/0/3857")
                .queryParam("filter", "S_INTERSECTS(geom,POINT(0 0))")
                .request().get();
        assertEquals(400, r.getStatus());
    }

    @Test
    public void testUnknownCollectionItemsIsNotFound() {
        assertEquals(404, target("/collections/no-such-collection/items").request().get().getStatus());
        assertEquals(404, target("/collections/no-such-collection/items").request().head().getStatus());
    }

    @Test
    public void testUnknownCollectionItemByIdIsNotFound() {
        assertEquals(404, target("/collections/no-such-collection/items/1").request().get().getStatus());
    }

    @Test
    public void testNextLinkIsFollowable() {
        // Force pagination with limit=1; include a crs param with reserved chars
        final String encodedCrs = "http%3A%2F%2Fwww.opengis.net%2Fdef%2Fcrs%2FEPSG%2F0%2F4326";
        final String firstPage = target("/collections/test_collection/items")
                .queryParam("limit", "1")
                .queryParam("crs", "http://www.opengis.net/def/crs/EPSG/0/4326")
                .request().get(String.class);

        List<String> nextHrefs = JsonPath.read(firstPage, "$.links[?(@.rel == 'next')].href");
        assertEquals(1, nextHrefs.size());
        String nextHref = nextHrefs.get(0);

        // Follow the next link via the in-memory test client. The base URL configured
        // for the server is https://localhost/hakuna; rewrite to the test base URI
        // while keeping the raw (already-encoded) query string intact.
        URI nextUri = URI.create(nextHref);
        URI followUri = URI.create(getBaseUri().toString().replaceAll("/$", "")
                + nextUri.getRawPath().replaceFirst("^/hakuna", "")
                + "?" + nextUri.getRawQuery());
        jakarta.ws.rs.core.Response r = client().target(followUri).request().get();
        assertEquals(200, r.getStatus());
    }

    @Test
    public void testNextLinkKeepsPropertiesSelection() {
        // Unknown names are ignored, but the selection must still reach the next link
        for (String selection : new String[] { "my_int", "nope,my_int" }) {
            final String firstPage = target("/collections/primitives/items")
                    .queryParam("properties", selection)
                    .queryParam("limit", "1")
                    .request().get(String.class);

            List<String> nextHrefs = JsonPath.read(firstPage, "$.links[?(@.rel == 'next')].href");
            assertEquals(1, nextHrefs.size());
            String nextHref = nextHrefs.get(0);
            assertTrue(nextHref.contains("properties="));

            URI nextUri = URI.create(nextHref);
            URI followUri = URI.create(getBaseUri().toString().replaceAll("/$", "")
                    + nextUri.getRawPath().replaceFirst("^/hakuna", "")
                    + "?" + nextUri.getRawQuery());
            String secondPage = client().target(followUri).request().get(String.class);

            Map<String, Object> properties = JsonPath.read(secondPage, "$.features[0].properties");
            assertEquals(Collections.singleton("my_int"), properties.keySet());
        }
    }

    @SuppressWarnings("unchecked")
    @Test
    public void testTestCollection() {
        final String response = target("/collections/test_collection").request().get(String.class);
        LOG.info(response);

        with(response)
                //
                .assertThat("$.id", equalTo("test_collection"))
                //
                .assertThat("$.title", equalTo("Test Collection"))

                .assertThat("$.extent.spatial.bbox", collectionWithSize(equalTo(1)))
                .assertThat("$.extent.spatial.bbox[0]", collectionWithSize(equalTo(4)))
                .assertThat("$.extent.spatial.bbox[0][0]", equalTo(-110.0))
                .assertThat("$.extent.spatial.bbox[0][1]", equalTo(-60.0))
                .assertThat("$.extent.spatial.bbox[0][2]", equalTo(140.0))
                .assertThat("$.extent.spatial.bbox[0][3]", equalTo(30.0))

                //
                .assertThat("$.links[?(@.rel == 'items')]", is(collectionWithSize(equalTo(2))))

                //
                .assertThat("$.links[?(@.rel == 'items')].href",
                        hasItems("https://localhost/hakuna/collections/test_collection/items",
                                "https://localhost/hakuna/collections/test_collection/items?f=json"));
    }

}
