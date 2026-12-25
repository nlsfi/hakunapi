package fi.nls.hakunapi.simple.webapp.jakarta;

import static com.jayway.jsonassert.JsonAssert.collectionWithSize;
import static com.jayway.jsonassert.JsonAssert.with;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.List;
import java.util.Map;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.core.Application;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.glassfish.jersey.test.JerseyTest;
import org.glassfish.jersey.test.TestProperties;
import org.junit.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.ConformanceClass;

import com.jayway.jsonpath.JsonPath;

import fi.nls.hakunapi.core.extension.ApiExtension;

import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;

public class ApiExtensionTest extends JerseyTest {

	private static final Logger LOG = LoggerFactory.getLogger(ApiExtensionTest.class);

	@Override
	protected Application configure() {
		enable(TestProperties.LOG_TRAFFIC);
		enable(TestProperties.DUMP_ENTITY);

		return boot("hakuna_api_extension/hakuna.properties");
	}

	private static Application boot(String configResource) {
		ClassLoader classLoader = ApiExtensionTest.class.getClassLoader();
		File file = new File(classLoader.getResource(configResource).getFile());

		System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

		final HakunaTestServletContext sc = new HakunaTestServletContext();
		final ServletContextEvent sce = new ServletContextEvent(sc);
		new HakunaContextListener().contextInitialized(sce);

		return new SimpleFeaturesApplication(sc);
	}

	@Test
	public void testExtensionPublishedOnlyWhenConfigured() throws Exception {
		String landing = target("/").request().get(String.class);
		LOG.info(landing);
		with(landing)
				.assertThat("$.links[?(@.rel == '" + TestApiExtensionFactory.LINK_REL + "')]",
						is(collectionWithSize(equalTo(1))))
				.assertThat("$.links[?(@.rel == '" + TestApiExtensionFactory.LINK_REL + "')].href",
						hasItems(endsWith("/" + TestApiExtensionFactory.LINK_REL)));

		String conformance = target("/conformance").request().get(String.class);
		LOG.info(conformance);
		with(conformance).assertThat("$.conformsTo", hasItems(equalTo(TestApiExtensionFactory.CONFORMANCE.uri)));

		String collections = target("/collections").request().get(String.class);
		LOG.info(collections);
		with(collections).assertThat("$.collections[*].id",
				hasItems(equalTo(TestApiExtensionFactory.COLLECTION_ID), equalTo("test_collection")));

		Response extCollection = target("/collections/" + TestApiExtensionFactory.COLLECTION_ID).request().get();
		assertEquals(200, extCollection.getStatus());
		with(extCollection.readEntity(String.class))
				.assertThat("$.id", equalTo(TestApiExtensionFactory.COLLECTION_ID))
				.assertThat("$.itemType", equalTo(TestApiExtensionFactory.ITEM_TYPE));

		Response unknownCollection = target("/collections/no-such-collection").request().get();
		assertEquals(404, unknownCollection.getStatus());
		assertEquals("private", unknownCollection.getHeaderString("Cache-Control"));
		unknownCollection.close();

		String featureCollection = target("/collections/test_collection").request().get(String.class);
		LOG.info(featureCollection);
		with(featureCollection)
				.assertThat("$.links[?(@.rel == '" + TestApiExtensionFactory.COLLECTION_LINK_REL + "')]",
						is(collectionWithSize(equalTo(1))));

		Response testfmt = target("/").queryParam("f", TestApiExtensionFactory.FORMAT_ID).request().get();
		assertEquals(200, testfmt.getStatus());
		assertTrue(testfmt.getMediaType().isCompatible(MediaType.APPLICATION_JSON_TYPE));
		testfmt.close();

		Response nonsense = target("/").queryParam("f", "nonsense").request().get();
		assertEquals(400, nonsense.getStatus());
		with(nonsense.readEntity(String.class))
				.assertThat("$.description", containsString(TestApiExtensionFactory.FORMAT_ID));

		JerseyTest plain = new JerseyTest() {
			@Override
			protected Application configure() {
				enable(TestProperties.LOG_TRAFFIC);
				enable(TestProperties.DUMP_ENTITY);

				return boot("hakuna/hakuna.properties");
			}
		};
		plain.setUp();
		try {
			landing = plain.target("/").request().get(String.class);
			LOG.info(landing);
			with(landing).assertThat("$.links[?(@.rel == '" + TestApiExtensionFactory.LINK_REL + "')]",
					is(collectionWithSize(equalTo(0))));

			conformance = plain.target("/conformance").request().get(String.class);
			LOG.info(conformance);
			with(conformance).assertThat("$.conformsTo",
					not(hasItems(equalTo(TestApiExtensionFactory.CONFORMANCE.uri))));

			Response plainCollection = plain.target("/collections/" + TestApiExtensionFactory.COLLECTION_ID)
					.request().get();
			assertEquals(404, plainCollection.getStatus());
			plainCollection.close();

			Response plainFormat = plain.target("/").queryParam("f", TestApiExtensionFactory.FORMAT_ID)
					.request().get();
			assertEquals(400, plainFormat.getStatus());
			plainFormat.close();
		} finally {
			plain.tearDown();
		}
	}

	@Test
	public void testCollectionProperties() {
		for (String path : new String[] { "/collections/test_collection", "/collections" }) {
			Response r = target(path).queryParam("lang", "sv").request("application/json").header("X-Test", "x").get();
			assertEquals("private", r.getHeaderString("Cache-Control"));
			String prefix = path.equals("/collections") ? "$.collections[?(@.id == 'test_collection')]" : "$";
			String json = r.readEntity(String.class);
			Object license = JsonPath.read(json, prefix + "." + TestApiExtensionFactory.COLLECTION_PROPERTY);
			String value = license instanceof List<?> list ? (String) list.get(0) : (String) license;
			assertEquals("test_collection " + path.substring(1) + " sv x", value);
			assertFalse(json.contains("\"properties\""));
		}
		with(target("/api").request().get(String.class)).assertThat(
				"$.components.schemas.collectionInfo.properties." + TestApiExtensionFactory.COLLECTION_PROPERTY + ".type",
				equalTo("string"));
	}

	@Test
	public void testCollectionPropertiesMustNotCollide() {
		SimpleFeatureServiceConfig service = new SimpleFeatureServiceConfig(Map.of(), List.of(), List.of());
		ApiExtension license = new TestApiExtensionFactory.TestApiExtension();
		service.setApiExtensions(List.of(license));
		assertThrows(IllegalArgumentException.class, () -> service.setApiExtensions(List.of(license, license)));
		ApiExtension title = new TestApiExtensionFactory.TestApiExtension() {
			@Override
			public Map<String, Schema<?>> getCollectionPropertySchemas() {
				return Map.of("title", new StringSchema());
			}
		};
		assertThrows(IllegalArgumentException.class, () -> service.setApiExtensions(List.of(title)));
	}

}
