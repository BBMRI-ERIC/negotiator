/// <reference types="cypress" />
import { describeWithFeature } from "../../support/featureFlags"

describeWithFeature("FEATURE_FLAG_PDF_EXPORT_ENABLED", "Test negotiation pdf download", () => {
  beforeEach(() => {
    cy.visit("http://localhost:8080")
    cy.login("Admin", "admin")
    // Go to negotiation.
    // Click the row itself: the whole table body can be partly covered by the tour popup
    cy.get(".primary-table-row").contains("UNDER REVIEW").parent().click()
  })

  // Download of merged pdf
  context("check if negotiation pdf download is working", () => {
    it("test if download pdf button is working", () => {
      // PDF downloads live in the header's "more actions" menu
      cy.get("[data-test=negotiation-actions-menu]").click()
      cy.get("#pdf-button").should("be.visible")
      cy.get("#pdf-button > .pdf-button").click()
      cy.get(".modal-content", { timeout: 10000 }).should("be.visible")
      cy.get(".modal-dialog > .modal-content").should("be.visible").contains("Downloading")
      cy.get('.col-12 > .alert', { timeout: 10000 }).should("be.visible").contains("File successfully saved")
    })
  })

  // Download of negotiation pdf
  context("check if merged negotiation pdf download is working", () => {
    it("test if download merged pdf button is working", () => {
      cy.get("[data-test=negotiation-actions-menu]").click()
      cy.get("#merged-pdf-button").should("be.visible")
      cy.get("#merged-pdf-button > .pdf-button").click()
      cy.get(".modal-content", { timeout: 10000 }).should("be.visible")
      cy.get(".modal-dialog > .modal-content").should("be.visible").contains("Downloading")
      cy.get('.col-12 > .alert', { timeout: 10000 }).should("be.visible").contains("File successfully saved")
    })
  })
})
