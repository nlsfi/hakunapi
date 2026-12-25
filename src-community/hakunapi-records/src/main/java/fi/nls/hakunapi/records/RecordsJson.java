package fi.nls.hakunapi.records;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.locationtech.jts.geom.Geometry;

import com.fasterxml.jackson.annotation.JsonInclude.Include;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.util.RawValue;

import fi.nls.hakunapi.core.geom.HakunaGeometryJTS;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.util.DefaultFloatingPointFormatter;
import fi.nls.hakunapi.geojson.hakuna.HakunaJsonWriter;
import fi.nls.hakunapi.html.model.HakunaGeoJSONGeometryWriterNoField;

/** The GeoJSON of recordGeoJSON.yaml and recordCollectionGeoJSON.yaml */
public class RecordsJson {

    private static final JsonMapper MAPPER = JsonMapper.builder()
            .changeDefaultPropertyInclusion(incl -> incl.withValueInclusion(Include.NON_NULL))
            .build();

    private RecordsJson() {
        // Static methods only
    }

    public static byte[] toBytes(Map<String, Object> json) {
        return MAPPER.writeValueAsBytes(json);
    }

    /** As maps, lists, strings, numbers and booleans, which is what a template can walk through */
    public static Map<String, Object> toTree(Map<String, Object> json) {
        return MAPPER.readValue(toBytes(json), MAPPER.getTypeFactory().constructMapType(LinkedHashMap.class, String.class, Object.class));
    }

    public static Map<String, Object> toFeature(CatalogRecord record, List<Link> ownLinks) throws Exception {
        List<Link> links = new ArrayList<>(ownLinks);
        links.addAll(record.getLinks());

        Map<String, Object> json = new LinkedHashMap<>();
        json.put("type", "Feature");
        json.put("id", record.getId());
        // Both are there also when not known: null, not missing
        json.put("time", record.getTime() == null ? null : record.getTime().toJson());
        json.put("geometry", record.getGeometry() == null ? null : new RawValue(toGeoJSON(record.getGeometry())));
        json.put("properties", record.getPropertiesJson());
        json.put("links", toJson(links));
        return json;
    }

    public static Map<String, Object> toFeatureCollection(List<Map<String, Object>> features, Integer numberMatched,
            List<Link> links) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("type", "FeatureCollection");
        json.put("timeStamp", Instant.now().toString());
        if (numberMatched != null) {
            json.put("numberMatched", numberMatched);
        }
        json.put("numberReturned", features.size());
        json.put("features", features);
        json.put("links", toJson(links));
        return json;
    }

    private static List<Map<String, Object>> toJson(List<Link> links) {
        List<Map<String, Object>> json = new ArrayList<>(links.size());
        for (Link link : links) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("href", link.getHref());
            o.put("rel", link.getRel());
            o.put("type", link.getType());
            if (link.getTitle() != null) {
                o.put("title", link.getTitle());
            }
            if (link.getHreflang() != null) {
                o.put("hreflang", link.getHreflang());
            }
            json.add(o);
        }
        return json;
    }

    private static String toGeoJSON(Geometry geometry) throws Exception {
        if (Geometry.TYPENAME_GEOMETRYCOLLECTION.equals(geometry.getGeometryType())) {
            StringBuilder json = new StringBuilder("{\"type\":\"GeometryCollection\",\"geometries\":[");
            for (int i = 0; i < geometry.getNumGeometries(); i++) {
                if (geometry.getGeometryN(i).isEmpty()) {
                    continue;
                }
                json.append(toGeoJSON(geometry.getGeometryN(i))).append(',');
            }
            json.setLength(json.length() - 1);
            return json.append("]}").toString();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (HakunaJsonWriter json = new HakunaJsonWriter(out, DefaultFloatingPointFormatter.DEFAULT_DEGREES)) {
            new HakunaGeometryJTS(geometry).write(
                    new HakunaGeoJSONGeometryWriterNoField(json, DefaultFloatingPointFormatter.DEFAULT_DEGREES));
        }
        return out.toString(StandardCharsets.UTF_8);
    }

}
