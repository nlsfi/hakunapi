package fi.nls.hakunapi.simple.postgis;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.filter.FilterOp;
import fi.nls.hakunapi.core.join.OneToOneJoin;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyString;
import fi.nls.hakunapi.simple.postgis.filter.PostGISIntersects;
import fi.nls.hakunapi.simple.postgis.filter.PostGISIntersectsIndex;
import fi.nls.hakunapi.simple.postgis.filter.PostgresArrayOverlaps;

public class PostGISIdentifierQuotingTest {

    @Test
    public void testToSQLQuotesEveryIdentifierAndDoublesQuotes() {
        assertEquals("\"t\".\"Pituus (m)\"", SQLUtil.toSQL("t", "Pituus (m)"));
        assertEquals("\"t\".\"a\"\"b\"", SQLUtil.toSQL("t", "a\"b"));
        assertEquals("\"t\".\"fid||(SELECT 'x')\"", SQLUtil.toSQL("t", "fid||(SELECT 'x')"));
        assertEquals("\"a\"\"b\"", SQLUtil.toSQL(null, "a\"b"));

        HakunaProperty prop = new HakunaPropertyString("x", "t\"1", "a\"b", true, false);
        assertEquals("ST_Intersects(\"t\"\"1\".\"a\"\"b\", ST_GeomFromWKB(?, ?))",
                new PostGISIntersects().toSQL(new Filter(FilterOp.INTERSECTS, prop, null)));
        assertEquals("\"t\"\"1\".\"a\"\"b\" && ST_GeomFromWKB(?, ?)",
                new PostGISIntersectsIndex().toSQL(new Filter(FilterOp.INTERSECTS_INDEX, prop, null)));
        assertEquals("\"t\"\"1\".\"a\"\"b\" && ?",
                new PostgresArrayOverlaps().toSQL(new Filter(FilterOp.ARRAY_OVERLAPS, prop, null)));
    }

    @Test
    public void testFromJoinAndOrderByQuoteAndKeepCast() {
        StringBuilder q = new StringBuilder();
        PostGISUtil.from(q, "pub", "t\"1");
        assertEquals(" FROM \"pub\".\"t\"\"1\"", q.toString());

        q.setLength(0);
        PostGISUtil.join(q, "pub", new OneToOneJoin("t1", "c1::text", "t2", "a\"b"));
        assertEquals(" JOIN \"pub\".\"t2\" ON CAST(\"pub\".\"t1\".\"c1\" AS text)=\"pub\".\"t2\".\"a\"\"b\"", q.toString());

        q.setLength(0);
        PostGISUtil.orderBy(q, new HakunaPropertyString("x", "t", "fid||(SELECT 'x')", true, false), false);
        assertEquals(" ORDER BY \"t\".\"fid||(SELECT 'x')\" DESC", q.toString());
    }

}
