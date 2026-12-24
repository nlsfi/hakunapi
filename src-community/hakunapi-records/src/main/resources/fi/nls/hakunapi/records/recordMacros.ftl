<#-- No script and nothing to fetch, so the pages work under any Content-Security-Policy, if not as pretty -->
<#macro head title>
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>${title}</title>
  <style>
    body { max-width: 60rem; margin: 0 auto; padding: 1rem; font-family: system-ui, sans-serif; line-height: 1.5; }
    dt { font-weight: 600; margin-top: .5rem; }
    dd { margin-left: 1rem; overflow-wrap: anywhere; }
    ul { padding-left: 1.2rem; }
    li.record { margin-bottom: 1rem; }
  </style>
</head>
</#macro>

<#-- Whatever a record has: strings, numbers, booleans, lists and objects -->
<#macro value v>
<#if v?is_hash_ex><dl><@entries v/></dl>
<#elseif v?is_enumerable><ul><#list v as item><li><#if item??><@value item/></#if></li></#list></ul>
<#elseif v?is_boolean>${v?c}
<#elseif v?is_number>${v?c}
<#elseif (v?starts_with("https://") || v?starts_with("http://")) && isSafeUrl(v)><a href="${v}">${v}</a>
<#else>${v}</#if>
</#macro>

<#-- Coordinates on one line -->
<#macro compact v><#if v?is_enumerable>[<#list v as item><@compact item/><#sep>, </#list>]<#else>${v?c}</#if></#macro>

<#macro entries o skip=[]>
<#list o as key, v><#if v?? && !skip?seq_contains(key)><dt>${key}</dt><dd><@value v/></dd></#if></#list>
</#macro>

<#macro links list>
<ul>
<#list list as link>
<li><#if isSafeUrl(link.href)><a href="${link.href}" rel="${link.rel}">${link.title!link.href}</a><#else>${link.title!link.href}</#if> (${link.rel}, ${link.type})</li>
</#list>
</ul>
</#macro>

<#macro record r skip=[]>
<dl>
<dt>id</dt><dd>${r.id}</dd>
<#if r.time??><dt>time</dt><dd><@value r.time/></dd></#if>
<#if r.geometry??><dt>geometry</dt><dd><#if r.geometry.coordinates??>${r.geometry.type} <@compact r.geometry.coordinates/><#else><@value r.geometry/></#if></dd></#if>
<@entries o=r.properties skip=skip/>
</dl>
<@links r.links/>
</#macro>
