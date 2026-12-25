<#import "recordMacros.ftl" as m>
<#assign page = model.json>
<!doctype html>
<html lang="${lang!'en'}">
<@m.head title=model.catalogTitle/>
<body>
<nav><a href="${basePathTrailingSlash}">Home</a> / <a href="${model.catalogHref}">${model.catalogTitle}</a></nav>
<main>
<h1>${model.catalogTitle}</h1>
<form method="get" role="search">
<#list model.params as name, v>
<#if name != "q" && name != "next"><input type="hidden" name="${name}" value="${v}"></#if>
</#list>
  <label>Search <input type="search" name="q" value="${model.params.q!""}"></label>
  <button>Search</button>
</form>
<p><#if page.numberMatched??>${page.numberMatched?c} records match, </#if>${page.numberReturned?c} on this page (${page.timeStamp})</p>
<ul>
<#list page.features as record>
<li class="record">
<#list record.links?filter(l -> l.rel == "self") as self><a href="${self.href}">${record.properties.title!record.id}</a></#list>
<#if record.properties.type??>(${record.properties.type})</#if>
<#if record.properties.description??><p>${record.properties.description}</p></#if>
<details><summary>${record.id}</summary><@m.record r=record skip=["title", "description"]/></details>
</li>
</#list>
</ul>
<@m.links page.links/>
</main>
</body>
</html>
