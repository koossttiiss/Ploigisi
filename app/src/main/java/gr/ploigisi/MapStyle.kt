package gr.ploigisi

/** Colours and drawing rules of the map, for day and night. */
class Pal(val land: String, val town: String, val block: String, val wood: String, val park: String, val sand: String, val sea: String, val seaText: String,
          val edge: String, val road: String, val main: String, val mainEdge: String, val motor: String, val motorEdge: String, val path: String,
          val label: String, val soft: String, val halo: String, val poi: String, val border: String,
          val panel: Int, val ink: Int, val soft2: Int, val chip: Int, val good: Int)

val DAY = Pal("#f3f4f2", "#eceeef", "#e2e5e8", "#d3ecd2", "#c4e8c6", "#f4ecd0", "#9bd8ee", "#1c5f7c",
    "#cfd5dc", "#ffffff", "#ffe9ad", "#e3c169", "#ffcf6b", "#d9a033", "#d5d9de",
    "#2f3945", "#5a6572", "#ffffff", "#46535f", "#9aa2ad",
    0xFFFFFFFF.toInt(), 0xFF1B2430.toInt(), 0xFF56616E.toInt(), 0xFFE6EDFB.toInt(), 0xFF1B7A3D.toInt())
val NIGHT = Pal("#232c3a", "#283242", "#303c4e", "#22403a", "#24483f", "#3a3a35", "#12304a", "#8fc1de",
    "#182030", "#465468", "#6b603f", "#1c2230", "#8d7539", "#1c2230", "#3a4658",
    "#e6ebf2", "#aeb9c7", "#1d2532", "#b9c4d1", "#6b7788",
    0xFF18202C.toInt(), 0xFFF2F5F9.toInt(), 0xFFB0BBC9.toInt(), 0xFF2C3A52.toInt(), 0xFF6FD894.toInt())

object MapStyle {
    private const val NAME = """["coalesce",["get","name:el"],["get","name"]]"""
    private fun w(vararg z: Double): String { // zoom, width pairs
        val b = StringBuilder("""["interpolate",["exponential",1.5],["zoom"]"""); for (i in z.indices) b.append(',').append(z[i]); return b.append(']').toString()
    }
    private fun cls(vararg c: String) = """["in",["get","class"],["literal",[${c.joinToString(",") { "\"$it\"" }}]]]"""

    // Every building gets one of five house colours, the same each time, from its height.
    private const val HOUSE = """["%",["+",["floor",["*",["get","render_height"],3]],["length",["to-string",["get","render_height"]]]],5]"""
    private fun five(v: List<String>) = """["match",$HOUSE,0,"${v[0]}",1,"${v[1]}",2,"${v[2]}",3,"${v[3]}","${v[4]}"]"""
    val WALLS = listOf("#efe6d8", "#f4efe6", "#e8dccb", "#ece9e4", "#e6d9cd"); val WALLS_NIGHT = listOf("#4a5468", "#525a68", "#4d5263", "#5a5a62", "#465066")
    private val roofs = listOf("#dcd5ca", "#e3ded6", "#d6cbbd", "#dad8d3", "#c9b3a3"); private val roofsNight = listOf("#5c677c", "#646c7a", "#5e6376", "#6b6a70", "#586378")

    fun json(p: Pal, tiles: String): String {
        val night = p === NIGHT
        val l = ArrayList<String>()
        fun fill(id: String, src: String, filter: String?, color: String, extra: String = "", min: Int = 0) {
            l += """{"id":"$id","type":"fill","source":"om","source-layer":"$src","minzoom":$min,${filter?.let { "\"filter\":$it," } ?: ""}"paint":{"fill-color":"$color"$extra}}"""
        }
        fun line(id: String, src: String, filter: String, color: String, width: String, min: Double = 0.0, extra: String = "", cap: String = "round") {
            l += """{"id":"$id","type":"line","source":"om","source-layer":"$src","minzoom":$min,"filter":$filter,"layout":{"line-cap":"$cap","line-join":"round"},"paint":{"line-color":"$color","line-width":$width$extra}}"""
        }
        l += """{"id":"bg","type":"background","paint":{"background-color":"${p.land}"}}"""
        fill("wood", "landcover", cls("wood", "grass", "wetland"), p.wood, ""","fill-opacity":0.65""")
        fill("sand", "landcover", cls("sand"), p.sand)
        fill("town", "landuse", cls("residential", "commercial", "retail", "industrial", "suburb", "neighbourhood"), p.town)
        fill("park0", "park", null, p.wood, ""","fill-opacity":0.5""")
        fill("park", "landcover", """["in",["get","subclass"],["literal",["park","garden","village_green","golf_course","recreation_ground"]]]""", p.park)
        fill("pitch", "landuse", cls("pitch", "stadium", "cemetery", "playground"), p.park, min = 13)
        fill("hosp", "landuse", cls("hospital", "school", "university", "college"), p.block, min = 12)
        line("river", "waterway", """["!=",["get","intermittent"],1]""", p.sea, w(9.0, 0.6, 14.0, 2.5, 18.0, 9.0), 9.0)
        fill("water", "water", null, p.sea)
        fill("apron", "aeroway", """["==",["geometry-type"],"Polygon"]""", p.block, min = 11)
        line("runway", "aeroway", """["==",["geometry-type"],"LineString"]""", p.edge, w(11.0, 1.5, 15.0, 16.0, 18.0, 60.0), 11.0)
        l += """{"id":"building","type":"fill","source":"om","source-layer":"building","minzoom":14,"paint":{"fill-color":"${p.block}","fill-outline-color":"${p.edge}","fill-opacity":["interpolate",["linear"],["zoom"],14,0,15,1]}}"""

        val minor = w(12.0, 0.8, 14.0, 3.0, 16.0, 9.0, 18.0, 24.0, 20.0, 60.0); val minorE = w(12.0, 1.4, 14.0, 4.4, 16.0, 11.0, 18.0, 27.0, 20.0, 64.0)
        val sec = w(9.0, 0.8, 12.0, 2.2, 14.0, 5.5, 16.0, 13.0, 18.0, 32.0, 20.0, 76.0); val secE = w(9.0, 1.6, 12.0, 3.4, 14.0, 7.2, 16.0, 15.0, 18.0, 35.0, 20.0, 80.0)
        val pri = w(7.0, 0.9, 10.0, 1.8, 12.0, 3.2, 14.0, 7.0, 16.0, 15.0, 18.0, 36.0, 20.0, 84.0); val priE = w(7.0, 1.5, 10.0, 2.8, 12.0, 4.6, 14.0, 8.8, 16.0, 17.5, 18.0, 39.0, 20.0, 88.0)
        val mot = w(5.0, 0.9, 9.0, 2.4, 12.0, 4.5, 14.0, 8.0, 16.0, 17.0, 18.0, 40.0, 20.0, 90.0); val motE = w(5.0, 1.6, 9.0, 3.6, 12.0, 6.2, 14.0, 10.0, 16.0, 19.5, 18.0, 43.0, 20.0, 94.0)
        val mc = cls("minor", "service"); val sc = cls("secondary", "tertiary"); val pc = cls("primary", "trunk"); val oc = cls("motorway")
        val t = "transportation"
        line("path", t, cls("path", "track"), p.path, w(13.0, 0.8, 16.0, 2.0, 19.0, 6.0), 13.0, ""","line-dasharray":[2,1.5]""", "butt")
        line("rail", t, cls("rail", "transit"), p.edge, w(9.0, 0.8, 16.0, 3.0), 9.0)
        line("ferry", t, cls("ferry"), p.seaText, "1.2", 6.0, ""","line-dasharray":[3,3],"line-opacity":0.5""", "butt")
        fun br(tag: String, br: String) {
            fun f(c: String) = """["all",$c,["${if (br == "bridge") "==" else "!="}",["get","brunnel"],"bridge"]]"""
            val o = ""","line-opacity":["case",["==",["get","brunnel"],"tunnel"],0.45,1]"""
            line("m0$tag", t, f(mc), p.edge, minorE, 12.5, o); line("s0$tag", t, f(sc), p.edge, secE, 9.0, o); line("p0$tag", t, f(pc), p.mainEdge, priE, 7.0, o); line("o0$tag", t, f(oc), p.motorEdge, motE, 5.0, o)
            line("m1$tag", t, f(mc), p.road, minor, 12.5, o); line("s1$tag", t, f(sc), p.road, sec, 9.0, o); line("p1$tag", t, f(pc), p.main, pri, 7.0, o); line("o1$tag", t, f(oc), p.motor, mot, 5.0, o)
        }
        br("", "no"); br("b", "bridge")
        line("border", "boundary", """["all",["==",["get","admin_level"],2],["!=",["get","maritime"],1]]""", p.border, "1.4", 3.0, ""","line-dasharray":[4,2]""", "butt")

        l += """{"id":"b3s","type":"fill","source":"om","source-layer":"building","minzoom":15,"layout":{"visibility":"none"},"paint":{"fill-color":"${if (night) "#0e1420" else "#8a93a0"}","fill-opacity":0.28,"fill-translate":[5,4]}}"""
        // The route sits above the roads and under the names.
        l += """{"id":"route0","type":"line","source":"route","layout":{"line-cap":"round","line-join":"round"},"paint":{"line-color":"#0f4fc4","line-width":${w(6.0, 5.0, 12.0, 8.0, 16.0, 17.0, 18.0, 30.0)}}}"""
        l += """{"id":"route1","type":"line","source":"route","layout":{"line-cap":"round","line-join":"round"},"paint":{"line-color":"#3b82f6","line-width":${w(6.0, 3.2, 12.0, 5.6, 16.0, 13.0, 18.0, 24.0)}}}"""

        val solid = """"source":"om","source-layer":"building","minzoom":15,"filter":["all",["has","render_height"],["!",["has","hide_3d"]]],"layout":{"visibility":"none"}"""
        l += """{"id":"b3w","type":"fill-extrusion",$solid,"paint":{"fill-extrusion-pattern":${five(List(5) { "wall$it" })},"fill-extrusion-height":["get","render_height"],"fill-extrusion-base":["coalesce",["get","render_min_height"],0]}}"""
        l += """{"id":"b3r","type":"fill-extrusion",$solid,"paint":{"fill-extrusion-color":${five(if (night) roofsNight else roofs)},"fill-extrusion-height":["+",["get","render_height"],0.9],"fill-extrusion-base":["get","render_height"]}}"""

        fun text(id: String, src: String, filter: String?, size: String, color: String, min: Double, font: String = "regular", layout: String = "", field: String = NAME, max: Double = 24.0, halo: String = p.halo) {
            l += """{"id":"$id","type":"symbol","source":"om","source-layer":"$src","minzoom":$min,"maxzoom":$max,${filter?.let { "\"filter\":$it," } ?: ""}"layout":{"text-field":$field,"text-font":["$font"],"text-size":$size$layout},"paint":{"text-color":"$color","text-halo-color":"$halo","text-halo-width":1.6}}"""
        }
        text("hn", "housenumber", null, "11", p.soft, 17.0, field = """["get","housenumber"]""")
        text("st2", "transportation_name", cls("minor", "service", "tertiary"), """["interpolate",["linear"],["zoom"],14,11,18,16]""", p.label, 14.0, layout = ""","symbol-placement":"line","symbol-spacing":300""")
        text("st1", "transportation_name", cls("motorway", "trunk", "primary", "secondary"), """["interpolate",["linear"],["zoom"],11,11,18,17]""", p.label, 11.5, layout = ""","symbol-placement":"line","symbol-spacing":350""")
        l += """{"id":"ref","type":"symbol","source":"om","source-layer":"transportation_name","minzoom":7,"filter":["all",["has","ref"],["in",["get","class"],["literal",["motorway","trunk","primary"]]]],
            "layout":{"symbol-placement":"point","text-field":["get","ref"],"text-font":["bold"],"text-size":10.5,"icon-image":"shield","icon-text-fit":"both","icon-text-fit-padding":[2,5,2,5],"symbol-spacing":400,"text-rotation-alignment":"viewport","icon-rotation-alignment":"viewport"},"paint":{"text-color":"#ffffff"}}"""
        val icon = """["match",["get","class"],"fuel","i-fuel","parking","i-park",["hospital","doctors","clinic"],"i-med","pharmacy","i-med",["restaurant","fast_food","cafe","bar","beer","ice_cream"],"i-food",["lodging","campsite"],"i-bed",["shop","grocery","clothing_store","bakery"],"i-shop",["bus","railway","ferry_terminal","airport"],"i-bus","i-dot"]"""
        fun poi(id: String, min: Double, f: String) { l += """{"id":"$id","type":"symbol","source":"om","source-layer":"poi","minzoom":$min,"filter":$f,
            "layout":{"icon-image":$icon,"text-field":$NAME,"text-font":["regular"],"text-size":11.5,"text-offset":[0,1.1],"text-anchor":"top","text-max-width":8,"text-optional":true,"symbol-sort-key":["get","rank"]},"paint":{"text-color":"${p.poi}","text-halo-color":"${p.halo}","text-halo-width":1.4}}""" }
        poi("poi3", 17.0, """["any",[">",["get","rank"],20],["==",["get","subclass"],"bus_stop"]]"""); poi("poi2", 15.5, """["all",["<=",["get","rank"],20],[">",["get","rank"],6],["!=",["get","subclass"],"bus_stop"]]"""); poi("poi1", 14.0, """["all",["<=",["get","rank"],6],["!=",["get","subclass"],"bus_stop"]]""")
        text("peak", "mountain_peak", """["<=",["get","rank"],3]""", "11.5", p.soft, 10.0, "italic")
        text("sea", "water_name", null, """["interpolate",["linear"],["zoom"],4,12,12,15]""", p.seaText, 4.0, "italic", halo = p.sea)
        text("pl4", "place", cls("suburb", "quarter", "neighbourhood", "hamlet"), """["interpolate",["linear"],["zoom"],11,11,16,15]""", p.soft, 11.5, max = 16.5)
        text("pl3", "place", cls("village"), """["interpolate",["linear"],["zoom"],9,11,14,16]""", p.label, 9.5, max = 16.0)
        text("pl2", "place", cls("town", "island"), """["interpolate",["linear"],["zoom"],7,11.5,13,19]""", p.label, 7.0, "bold", max = 15.0)
        text("pl1", "place", cls("city"), """["interpolate",["linear"],["zoom"],4,12,12,24]""", p.label, 4.0, "bold", max = 14.0)
        l += """{"id":"lights","type":"symbol","source":"om","source-layer":"lights","minzoom":15,"layout":{"icon-image":"light","icon-allow-overlap":true,"icon-ignore-placement":true,"icon-size":["interpolate",["linear"],["zoom"],15,0.7,16.5,1,18.5,1.35]}}"""
        l += """{"id":"pin","type":"symbol","source":"pin","layout":{"icon-image":"pin","icon-anchor":"bottom","icon-allow-overlap":true,"icon-ignore-placement":true}}"""
        l += """{"id":"me","type":"symbol","source":"me","layout":{"icon-image":["get","i"],"icon-rotate":["get","b"],"icon-rotation-alignment":"map","icon-pitch-alignment":"map","icon-allow-overlap":true,"icon-ignore-placement":true}}"""
        val none = """{"type":"FeatureCollection","features":[]}"""
        return """{"version":8,"light":{"anchor":"viewport","intensity":${if (night) 0.25 else 0.22},"position":[1.2,210,35]},"glyphs":"asset://glyphs/{fontstack}/{range}.pbf","sources":{"om":{"type":"vector","url":"$tiles"},
            "route":{"type":"geojson","data":$none},"pin":{"type":"geojson","data":$none},"me":{"type":"geojson","data":$none}},"layers":[${l.joinToString(",")}]}"""
    }
}
