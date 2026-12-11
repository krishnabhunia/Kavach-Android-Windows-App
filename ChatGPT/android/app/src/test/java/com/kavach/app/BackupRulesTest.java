package com.kavach.app;

import static org.junit.Assert.*;
import java.io.File;
import java.util.HashSet;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

public class BackupRulesTest {
    private Document parse(String path) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(new File(path));
    }

    @Test public void manifestExplicitlyDisablesBackupAndReferencesTransferRules() throws Exception {
        Element app = (Element) parse("src/main/AndroidManifest.xml").getElementsByTagName("application").item(0);
        String android = "http://schemas.android.com/apk/res/android";
        assertEquals("false", app.getAttributeNS(android, "allowBackup"));
        assertEquals("false", app.getAttributeNS(android, "fullBackupContent"));
        assertEquals("@xml/data_extraction_rules", app.getAttributeNS(android, "dataExtractionRules"));
    }

    @Test public void credentialsAndCachesAreExcludedFromBothTransferPaths() throws Exception {
        Document rules = parse("src/main/res/xml/data_extraction_rules.xml");
        Set<String> expected = Set.of("root", "file", "database", "sharedpref", "external",
                "device_root", "device_file", "device_database", "device_sharedpref");
        for (String transfer : new String[]{"cloud-backup", "device-transfer"}) {
            NodeList paths = rules.getElementsByTagName(transfer);
            assertEquals("Missing or duplicate transfer policy: " + transfer, 1, paths.getLength());
            Element policy = (Element) paths.item(0);
            assertEquals(0, policy.getElementsByTagName("include").getLength());
            NodeList exclusions = policy.getElementsByTagName("exclude");
            Set<String> actual = new HashSet<>();
            for (int index = 0; index < exclusions.getLength(); index++) {
                Element exclude = (Element) exclusions.item(index);
                assertEquals("Partial exclusion in " + transfer, ".", exclude.getAttribute("path"));
                actual.add(exclude.getAttribute("domain"));
            }
            assertEquals("Sensitive data domain can be copied by " + transfer, expected, actual);
        }
    }
}
