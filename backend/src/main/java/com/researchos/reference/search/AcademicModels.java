package com.researchos.reference.search;

import java.util.ArrayList;
import java.util.List;

/**
 * 学术检索统一对象。字段允许为空，不猜测缺失信息。
 */
public final class AcademicModels {

    private AcademicModels() {
    }

    /** 开放获取全文位置候选（用于后续下载阶段选择版本）。 */
    public record OaLocation(
            String pdfUrl,
            String landingPageUrl,
            String sourceName,
            String hostType,
            String version,
            String license,
            Boolean isOa,
            String oaStatus) {
    }

    /** 单个数据源返回的论文候选。 */
    public static class AcademicWork {
        private String source;
        private String externalId;
        private String doi;
        private String title;
        private List<String> authors = new ArrayList<>();
        private Integer year;
        private String journal;
        private String abstractText;
        private String oaStatus;
        private String oaUrl;
        private String landingPageUrl;
        private List<OaLocation> locations = new ArrayList<>();

        public String getSource() {
            return source;
        }

        public void setSource(String source) {
            this.source = source;
        }

        public String getExternalId() {
            return externalId;
        }

        public void setExternalId(String externalId) {
            this.externalId = externalId;
        }

        public String getDoi() {
            return doi;
        }

        public void setDoi(String doi) {
            this.doi = doi;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public List<String> getAuthors() {
            return authors;
        }

        public void setAuthors(List<String> authors) {
            this.authors = authors == null ? new ArrayList<>() : authors;
        }

        public Integer getYear() {
            return year;
        }

        public void setYear(Integer year) {
            this.year = year;
        }

        public String getJournal() {
            return journal;
        }

        public void setJournal(String journal) {
            this.journal = journal;
        }

        public String getAbstractText() {
            return abstractText;
        }

        public void setAbstractText(String abstractText) {
            this.abstractText = abstractText;
        }

        public String getOaStatus() {
            return oaStatus;
        }

        public void setOaStatus(String oaStatus) {
            this.oaStatus = oaStatus;
        }

        public String getOaUrl() {
            return oaUrl;
        }

        public void setOaUrl(String oaUrl) {
            this.oaUrl = oaUrl;
        }

        public String getLandingPageUrl() {
            return landingPageUrl;
        }

        public void setLandingPageUrl(String landingPageUrl) {
            this.landingPageUrl = landingPageUrl;
        }

        public List<OaLocation> getLocations() {
            return locations;
        }

        public void setLocations(List<OaLocation> locations) {
            this.locations = locations == null ? new ArrayList<>() : locations;
        }

        /**
         * 用补充来源（OpenAlex / Unpaywall / Semantic Scholar）补全缺失字段与开放获取信息，
         * 不覆盖已有非空基础元数据。
         */
        public void supplement(AcademicWork other) {
            if (other == null) {
                return;
            }
            if (isBlank(doi) && !isBlank(other.doi)) {
                doi = other.doi;
            }
            if (isBlank(title) && !isBlank(other.title)) {
                title = other.title;
            }
            if ((authors == null || authors.isEmpty()) && other.authors != null && !other.authors.isEmpty()) {
                authors = new ArrayList<>(other.authors);
            }
            if (year == null && other.year != null) {
                year = other.year;
            }
            if (isBlank(journal) && !isBlank(other.journal)) {
                journal = other.journal;
            }
            if (isBlank(abstractText) && !isBlank(other.abstractText)) {
                abstractText = other.abstractText;
            }
            if (isBlank(oaStatus) && !isBlank(other.oaStatus)) {
                oaStatus = other.oaStatus;
            }
            if (isBlank(oaUrl) && !isBlank(other.oaUrl)) {
                oaUrl = other.oaUrl;
            }
            if (isBlank(landingPageUrl) && !isBlank(other.landingPageUrl)) {
                landingPageUrl = other.landingPageUrl;
            }
            if (other.locations != null && !other.locations.isEmpty()) {
                if (locations == null) {
                    locations = new ArrayList<>();
                }
                for (OaLocation location : other.locations) {
                    if (!locations.contains(location)) {
                        locations.add(location);
                    }
                }
            }
            if (isBlank(externalId) && !isBlank(other.externalId)) {
                externalId = other.externalId;
            }
        }

        private boolean isBlank(String value) {
            return value == null || value.isBlank();
        }
    }
}
