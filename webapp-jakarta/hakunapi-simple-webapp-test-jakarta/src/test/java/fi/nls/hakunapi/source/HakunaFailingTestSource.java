package fi.nls.hakunapi.source;

import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.sql.SQLTransientException;

import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;

/** Fails when the feature after the last one is asked for. The name of the collection tells how. */
public class HakunaFailingTestSource extends HakunaTestSource {

    @Override
    protected HakunaTestSourceFeatureType createFeatureType() {
        return new HakunaTestSourceFeatureType() {
            @Override
            public FeatureProducer getFeatureProducer() {
                return new FailingProducer(super.getFeatureProducer(), getName());
            }
        };
    }

    private static SQLException failure(String collection) {
        switch (collection) {
        case "timeout": return new SQLTimeoutException("s3://secret");
        case "overload": return new SQLTransientException("s3://secret");
        case "cached": return new SQLException("s3://secret", "57014");
        default: return new SQLException("s3://secret");
        }
    }

    private static class FailingProducer implements FeatureProducer {

        private final FeatureProducer producer;
        private final String collection;

        private FailingProducer(FeatureProducer producer, String collection) {
            this.producer = producer;
            this.collection = collection;
        }

        @Override
        public int getNumberMatched(GetFeatureRequest request, GetFeatureCollection col) throws Exception {
            throw failure(collection);
        }

        @Override
        public FeatureStream getFeatures(GetFeatureRequest request, GetFeatureCollection col) throws Exception {
            FeatureStream features = producer.getFeatures(request, col);
            return new FeatureStream() {
                @Override
                public boolean hasNext() {
                    if (!features.hasNext()) {
                        throw new IllegalStateException("Failed to retrieve more features", failure(collection));
                    }
                    return true;
                }

                @Override
                public ValueProvider next() {
                    return features.next();
                }

                @Override
                public void close() throws Exception {
                    features.close();
                }
            };
        }
    }

}
