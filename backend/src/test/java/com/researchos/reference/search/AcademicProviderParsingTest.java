package com.researchos.reference.search;

import com.researchos.reference.search.AcademicModels.AcademicWork;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class AcademicProviderParsingTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void parsesCrossrefOpenAlexSemanticScholarAndUnpaywallResponses() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/works/", exchange -> respond(exchange, """
                {"message":{"DOI":"10.1007/s11633-023-1459-z",
                 "title":["Deep Industrial Image Anomaly Detection"],
                 "author":[{"given":"Jiaqi","family":"Liu"},{"given":"Guoyang","family":"Xie"}],
                 "issued":{"date-parts":[[2023]]},
                 "container-title":["Machine Intelligence Research"],
                 "abstract":"<jats:p>Survey abstract &amp; details.</jats:p>"}}
                """));
        server.createContext("/works/https://doi.org/", exchange -> respond(exchange, """
                {"id":"https://openalex.org/W123","doi":"https://doi.org/10.1007/s11633-023-1459-z",
                 "title":"Deep Industrial Image Anomaly Detection",
                 "publication_year":2023,
                 "authorships":[{"author":{"display_name":"Jiaqi Liu"}}],
                 "primary_location":{"source":{"display_name":"Machine Intelligence Research"}},
                 "abstract_inverted_index":{"Abstract":[0,2],"great":[1]},
                 "open_access":{"oa_status":"green","oa_url":"https://repo.example.com/paper.pdf"},
                 "best_oa_location":{"pdf_url":"https://repo.example.com/paper.pdf","landing_page_url":"https://repo.example.com/landing","is_oa":true,"version":"acceptedVersion","source":{"display_name":"Repository","type":"repository"}},
                 "locations":[{"pdf_url":"https://repo.example.com/paper.pdf","landing_page_url":"https://repo.example.com/landing","is_oa":true,"source":{"display_name":"Repository","type":"repository"}}]}
                """));
        server.createContext("/paper/DOI:", exchange -> respond(exchange, """
                {"paperId":"s2-123","title":"Deep Industrial Image Anomaly Detection",
                 "abstract":"S2 abstract","year":2023,"venue":"MIR",
                 "authors":[{"name":"Jiaqi Liu"}],"externalIds":{"DOI":"10.1007/s11633-023-1459-z"},
                 "openAccessPdf":{"url":"https://s2.example.com/paper.pdf","license":"CC"}}
                """));
        server.createContext("/10.1007/", exchange -> respond(exchange, """
                {"doi":"10.1007/s11633-023-1459-z","title":"Deep Industrial Image Anomaly Detection",
                 "year":2023,"journal_name":"Machine Intelligence Research","is_oa":true,"oa_status":"hybrid",
                 "best_oa_location":{"url_for_pdf":"https://publisher.example.com/paper.pdf","url":"https://publisher.example.com/landing","host_type":"publisher","version":"publishedVersion","license":"cc-by"},
                 "oa_locations":[{"url_for_pdf":"https://publisher.example.com/paper.pdf","url":"https://publisher.example.com/landing","host_type":"publisher","version":"publishedVersion","license":"cc-by"}]}
                """));
        server.start();

        AcademicSearchProperties properties = new AcademicSearchProperties();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        properties.setCrossrefBaseUrl(base);
        properties.setOpenalexBaseUrl(base);
        properties.setSemanticScholarBaseUrl(base);
        properties.setUnpaywallBaseUrl(base);
        properties.setContactEmail("demo@research.local");
        properties.setUnpaywallEmail("demo@research.local");
        properties.setCrossrefMinIntervalMs(0);
        properties.setOpenalexMinIntervalMs(0);
        properties.setSemanticScholarMinIntervalMs(0);
        properties.setUnpaywallMinIntervalMs(0);
        AcademicHttpClient httpClient = new AcademicHttpClient(properties);

        Optional<AcademicWork> crossref = new CrossrefClient(properties, httpClient)
                .findByDoi("10.1007/s11633-023-1459-z");
        assertThat(crossref).isPresent();
        assertThat(crossref.get().getTitle()).isEqualTo("Deep Industrial Image Anomaly Detection");
        assertThat(crossref.get().getAuthors()).containsExactly("Jiaqi Liu", "Guoyang Xie");
        assertThat(crossref.get().getYear()).isEqualTo(2023);
        assertThat(crossref.get().getAbstractText()).isEqualTo("Survey abstract & details.");

        Optional<AcademicWork> openAlex = new OpenAlexClient(properties, httpClient)
                .findByDoi("10.1007/s11633-023-1459-z");
        assertThat(openAlex).isPresent();
        assertThat(openAlex.get().getExternalId()).isEqualTo("W123");
        assertThat(openAlex.get().getDoi()).isEqualTo("10.1007/s11633-023-1459-z");
        assertThat(openAlex.get().getAbstractText()).isEqualTo("Abstract great Abstract");
        assertThat(openAlex.get().getOaStatus()).isEqualTo("green");
        assertThat(openAlex.get().getOaUrl()).isEqualTo("https://repo.example.com/paper.pdf");
        assertThat(openAlex.get().getLocations()).isNotEmpty();

        Optional<AcademicWork> s2 = new SemanticScholarClient(properties, httpClient)
                .findByDoi("10.1007/s11633-023-1459-z");
        assertThat(s2).isPresent();
        assertThat(s2.get().getExternalId()).isEqualTo("s2-123");
        assertThat(s2.get().getOaUrl()).isEqualTo("https://s2.example.com/paper.pdf");

        Optional<AcademicWork> unpaywall = new UnpaywallClient(properties, httpClient)
                .findByDoi("10.1007/s11633-023-1459-z");
        assertThat(unpaywall).isPresent();
        assertThat(unpaywall.get().getOaStatus()).isEqualTo("hybrid");
        assertThat(unpaywall.get().getOaUrl()).isEqualTo("https://publisher.example.com/paper.pdf");
        assertThat(unpaywall.get().getLandingPageUrl()).isEqualTo("https://publisher.example.com/landing");
    }

    private void respond(HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
