/// <reference types="cypress" />

describe("Test access negotiations", () => {
    beforeEach(() => {
        cy.visit("http://localhost:8080")
        cy.login("Admin", "admin")
    })

    context("check if negotiation is visible", () => {
        it("test if table contains negotiation", () => {
            // Number of negotiation is more than 0
            cy.get(".negotiations-number").should("be.visible")
            cy.get(".negotiations-number").invoke("text").then((text) => {
                // Should not be "0", but can contain "0" if it's "10", "20", etc.
                expect(text.trim()).not.to.equal("0")
            })

            // Negotiation is visible in table view
            cy.get("tbody > :nth-child(2) > a >").should("be.visible")
            cy.get("tbody > :nth-child(2) > a  > :nth-child(2)").should("be.visible")
            cy.get("tbody > :nth-child(2) > a  > :nth-child(3)").should("be.visible")
            cy.get("tbody > :nth-child(2) > a  > :nth-child(4)").should("be.visible")
            cy.get("tbody > :nth-child(2) > a  > :nth-child(5)").should("be.visible")
            cy.get("tbody > :nth-child(2) > a  > :nth-child(6)").should("be.visible")
        })

        it("test if card contains negotiation", () => {
            // Negotiation is visible in card view
            cy.get(".text-end > :nth-child(1)").click()

            // First negotiation
            cy.get(":nth-child(1) > .card").should("be.visible")
            cy.get(":nth-child(1) > .card > .card-header").should("be.visible")
            cy.get(":nth-child(1) > .card > .card-header > [data-test=negotiation-card-status]").should("be.visible")
            cy.get(":nth-child(1) > .card > .card-body > :nth-child(1)").should("be.visible")
            cy.get(":nth-child(1) > .card > .card-body > :nth-child(2)").should("be.visible")
            cy.get(":nth-child(1) > .card > .card-body > :nth-child(3)").should("be.visible")

            // Second negotiation
            cy.get(":nth-child(2) > .card").should("be.visible")
            cy.get(":nth-child(2) > .card > .card-header").should("be.visible")
            cy.get(":nth-child(2) > .card > .card-header > [data-test=negotiation-card-status]").should("be.visible")
            cy.get(":nth-child(2) > .card > .card-body > :nth-child(1)").should("be.visible")
            cy.get(":nth-child(2) > .card > .card-body > :nth-child(2)").should("be.visible")
            cy.get(":nth-child(2) > .card > .card-body > :nth-child(3)").should("be.visible")
        })

        it("test if negotiation page contains all fields", () => {
            // Click the row itself: the whole table body can be partly covered by the tour popup
            cy.get(".primary-table-row").contains("UNDER REVIEW").parent().click()

            cy.url().should("contain", "/negotiations")
            //  Title
            cy.get(".row-col-2 > .fw-bold")
            //  Badge
            cy.get("[data-test=negotiation-status-badge]")
            // PROJECT, REQUEST and ETHICS VOTE each have their own tab; minFields matches
            // the default access form used by the seeded negotiations
            const payloadSections = [
                { id: "project", minFields: 9 },
                { id: "request", minFields: 5 },
                { id: "ethics-vote", minFields: 2 },
            ]

            // The first section is selected by default and only its pane is shown
            cy.get("[data-test=negotiation-tab-project]").should("have.class", "active")
            cy.get("[data-test=negotiation-tab-pane-project]").should("be.visible")
            cy.get("[data-test=negotiation-tab-pane-request]").should("not.be.visible")

            payloadSections.forEach(({ id, minFields }) => {
                cy.get(`[data-test=negotiation-tab-${id}]`).click()
                cy.url().should("contain", `tab=${id}`)
                cy.get(`[data-test=negotiation-tab-pane-${id}]`)
                    .should("be.visible")
                    .children()
                    .should("have.length.at.least", minFields)
            })

            // ATTACHMENTS
            cy.get("[data-test=negotiation-tab-attachments]").click()
            cy.get("[data-test=negotiation-tab-pane-attachments]").should("be.visible")

            // SEARCH PARAMETERS
            cy.get("[data-test=negotiation-tab-search-parameters]").click()
            cy.get("[data-test=negotiation-tab-pane-search-parameters] pre").should("be.visible")
            cy.get("[data-test=negotiation-tab-pane-ethics-vote]").should("not.be.visible")

            // The selected tab is kept in the URL, so it survives a reload
            cy.reload()
            cy.get("[data-test=negotiation-tab-search-parameters]").should("have.class", "active")
            cy.get("[data-test=negotiation-tab-pane-search-parameters]").should("be.visible")

            // COLLECTIONS stay visible below the tabs
            cy.get("[data-test=negotiation-resources]").should("be.visible")

            // Details line under the title (there is no DETAILS tab any more)
            cy.get("[data-test=negotiation-tab-details]").should("not.exist")
            //  Author, linking to their email:
            cy.get("[data-test=negotiation-author]")
                .should("be.visible")
                .and("have.attr", "href")
                .and("include", "mailto:")
            //  Negotiation ID:
            cy.get("[data-test=negotiation-display-id]").should("be.visible")
            //  Submitted at:
            cy.get("[data-test=negotiation-submitted-at]").should("be.visible")
            //  UUID copy button, shown to admins only:
            cy.get("[data-test=negotiation-uuid]").should("be.visible")

            // Header
            //  Status:
            cy.get("[data-test=negotiation-status-badge]").should("be.visible")
            //  Author, ID and submitted date
            cy.get("[data-test=negotiation-meta]").should("be.visible")
            //  More actions menu (PDF downloads, transfer, collaborators)
            cy.get("[data-test=negotiation-actions-menu]").click()
            cy.get(".negotiation-actions-menu").should("be.visible")
        })
    })
})
