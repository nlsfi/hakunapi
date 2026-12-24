package fi.nls.hakunapi.records;

import fi.nls.hakunapi.core.operation.ApiOperation;
import fi.nls.hakunapi.core.operation.ApiTag;

public class GetRecordOperation implements ApiOperation {

    @Override
    public String getSummary() {
        return "Retrieve a record";
    }

    @Override
    public String getDescription() {
        return "One record of a catalog.";
    }

    @Override
    public String getOperationId() {
        return "getRecord";
    }

    @Override
    public String get200Description() {
        return "The record.";
    }

    @Override
    public ApiTag getTag() {
        return ApiTag.Records;
    }

}
