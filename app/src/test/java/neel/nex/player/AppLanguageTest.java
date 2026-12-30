package neel.nex.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import javax.xml.parsers.DocumentBuilderFactory;

/** Unit tests for AppLanguage and Russian localization completeness. */
public class AppLanguageTest {

    private static File resDir(String sub) {
        String[] candidates = {
                "src/main/res/" + sub,
                "app/src/main/res/" + sub,
                "../app/src/main/res/" + sub
        };
        for (String c : candidates) {
            File f = new File(c);
            if (f.isDirectory()) return f;
        }
        fail("cannot locate res/" + sub);
        return null;
    }

    @Test public void normalizeAndLabels() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.normalize(null));
        assertEquals(AppLanguage.SYSTEM, AppLanguage.normalize(""));
        assertEquals(AppLanguage.SYSTEM, AppLanguage.normalize("system"));
        assertEquals(AppLanguage.SYSTEM, AppLanguage.normalize("de"));
        assertEquals(AppLanguage.EN, AppLanguage.normalize("en"));
        assertEquals(AppLanguage.EN, AppLanguage.normalize("en-US"));
        assertEquals(AppLanguage.RU, AppLanguage.normalize("ru"));
        assertEquals(AppLanguage.RU, AppLanguage.normalize("ru-RU"));
        assertEquals(AppLanguage.RU, AppLanguage.normalize("RU_ru"));

        assertEquals(0, AppLanguage.indexOf("system"));
        assertEquals(1, AppLanguage.indexOf("en"));
        assertEquals(2, AppLanguage.indexOf("ru"));

        assertEquals(R.string.settings_app_lang_system, AppLanguage.labelRes("system"));
        assertEquals(R.string.settings_app_lang_en, AppLanguage.labelRes("en"));
        assertEquals(R.string.settings_app_lang_ru, AppLanguage.labelRes("ru"));
    }

    @Test public void russianStringsCompleteAndValid() throws Exception {
        File enDir = resDir("values");
        File ruDir = resDir("values-ru");
        File[] enFiles = enDir.listFiles((d, name) -> name.startsWith("strings") && name.endsWith(".xml"));
        assertTrue(enFiles != null && enFiles.length > 0);

        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        int checkedStrings = 0;
        int checkedPlurals = 0;

        for (File enFile : enFiles) {
            File ruFile = new File(ruDir, enFile.getName());
            assertTrue("Missing values-ru/" + enFile.getName(), ruFile.isFile());

            Document enDoc = dbf.newDocumentBuilder().parse(enFile);
            Document ruDoc = dbf.newDocumentBuilder().parse(ruFile);

            Set<String> ruStrings = new HashSet<>();
            NodeList ruStrNodes = ruDoc.getElementsByTagName("string");
            for (int i = 0; i < ruStrNodes.getLength(); i++) {
                ruStrings.add(((Element) ruStrNodes.item(i)).getAttribute("name"));
            }

            NodeList enStrNodes = enDoc.getElementsByTagName("string");
            for (int i = 0; i < enStrNodes.getLength(); i++) {
                Element el = (Element) enStrNodes.item(i);
                if ("false".equals(el.getAttribute("translatable"))) continue;
                String name = el.getAttribute("name");
                assertTrue("Missing Russian string " + name + " in " + enFile.getName(),
                        ruStrings.contains(name));
                checkedStrings++;
            }

            Map<String, Set<String>> ruPlurals = new HashMap<>();
            NodeList ruPlNodes = ruDoc.getElementsByTagName("plurals");
            for (int i = 0; i < ruPlNodes.getLength(); i++) {
                Element pl = (Element) ruPlNodes.item(i);
                Set<String> qs = new HashSet<>();
                NodeList items = pl.getElementsByTagName("item");
                for (int j = 0; j < items.getLength(); j++) {
                    qs.add(((Element) items.item(j)).getAttribute("quantity"));
                }
                ruPlurals.put(pl.getAttribute("name"), qs);
            }

            NodeList enPlNodes = enDoc.getElementsByTagName("plurals");
            for (int i = 0; i < enPlNodes.getLength(); i++) {
                String name = ((Element) enPlNodes.item(i)).getAttribute("name");
                Set<String> qs = ruPlurals.get(name);
                assertTrue("Missing Russian plurals " + name + " in " + enFile.getName(), qs != null);
                for (String q : new String[]{"one", "few", "many", "other"}) {
                    assertTrue("Russian plurals " + name + " missing quantity " + q, qs.contains(q));
                }
                checkedPlurals++;
            }
        }
        assertTrue("Expected > 900 strings checked", checkedStrings > 900);
        assertTrue("Expected >= 11 plurals checked", checkedPlurals >= 11);
    }
}
