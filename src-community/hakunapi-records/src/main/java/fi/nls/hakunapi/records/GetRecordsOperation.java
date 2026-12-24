package fi.nls.hakunapi.records;

import fi.nls.hakunapi.core.operation.ApiOperation;
import fi.nls.hakunapi.core.operation.ApiTag;

public class GetRecordsOperation implements ApiOperation {

    @Override
    public String getSummary() {
        return "Retrieve records";
    }

    @Override
    public String getDescription() {
        return "Records of a catalog that match all the conditions, a page at a time.";
    }

    @Override
    public String getOperationId() {
        return "getRecords";
    }

    @Override
    public String get200Description() {
        return "The first or the next records matching the selection parameters.";
    }

    @Override
    public ApiTag getTag() {
        return ApiTag.Records;
    }

}
