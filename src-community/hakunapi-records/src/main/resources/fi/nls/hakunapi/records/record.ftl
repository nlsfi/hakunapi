<#import "recordMacros.ftl" as m>
<#assign record = model.json>
<#assign title = record.properties.title!record.id>
<!doctype html>
<html lang="${lang!'en'}">
<@m.head title=title/>
<body>
<nav><a href="${basePathTrailingSlash}">Home</a> / <a href="${model.catalogHref}">${model.catalogTitle}</a></nav>
<main>
<h1>${title}</h1>
<#if record.properties.description??><p>${record.properties.description}</p></#if>
<@m.record r=record skip=["title", "description"]/>
</main>
</body>
</html>
