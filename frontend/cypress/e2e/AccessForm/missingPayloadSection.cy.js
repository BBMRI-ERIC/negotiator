/// <reference types="cypress" />

// The access form is built live from the resources' current access forms, while
// the negotiation payload is the JSON saved at the last save. A section added to
// an access form after that save is in the form but not in the payload (#1444).
// The ethics-vote section (step 3) of the dev access form has one TEXT_LARGE
// element (ethics-vote).
const BASE_URL = 'http://localhost:8080'

describe('Test the edit page with a payload that lacks a section', () => {
  let draftNegotiation

  beforeEach(() => {
    draftNegotiation = null

    cy.visit(BASE_URL)
    cy.login('Admin', 'admin')

    cy.get('[data-test=new-request-open-modal-button]').should('be.visible')
    cy.wait(500)
    cy.get('[data-test=new-request-open-modal-button]').click()
    cy.wait(500)
    cy.get('[data-test=new-request-modal-start-button]').should('be.visible')

    cy.window().then((win) => {
      cy.stub(win, 'open')
        .callsFake((url) => {
          return win.open.wrappedMethod.call(win, url, '_self')
        })
        .as('open')
    })
    // The last access form loaded is the draft the page settles on, also after
    // a merge into an existing draft.
    cy.intercept('GET', '**/api/v3/negotiations/*/access-form', (req) => {
      draftNegotiation = {
        id: req.url.match(/negotiations\/([^/]+)\/access-form/)[1],
        authorization: req.headers.authorization,
      }
    }).as('accessForm')
    cy.get('[data-test=new-request-modal-start-button]').click()
    cy.wait('@accessForm')
    cy.get('[data-test=form-navigation-next-button]').should('be.visible')
    cy.wait(1000)
  })

  afterEach(() => {
    if (draftNegotiation) {
      cy.request({
        method: 'DELETE',
        url: `${BASE_URL}/api/v3/negotiations/${draftNegotiation.id}`,
        headers: { Authorization: draftNegotiation.authorization },
      })
    }
  })

  it('shows the missing section with empty values', () => {
    cy.intercept('PATCH', '**/api/v3/negotiations/*').as('patch')
    cy.then(() => {
      cy.visit(`${BASE_URL}/edit/requests/${draftNegotiation.id}?step=3`)
    })
    cy.get('textarea').should('be.visible')
    cy.get('textarea').clear()
    cy.get('textarea').type('saved ethics vote')
    cy.get('textarea').blur()
    cy.wait('@patch')

    // A single * does not match the /access-form path.
    cy.intercept('GET', '**/api/v3/negotiations/*', (req) => {
      req.continue((res) => {
        if (res.body?.payload) {
          delete res.body.payload['ethics-vote']
        }
      })
    }).as('negotiation')
    cy.then(() => {
      cy.visit(`${BASE_URL}/edit/requests/${draftNegotiation.id}?step=3`)
    })
    cy.wait('@negotiation')
    cy.get('textarea').should('be.visible').and('have.value', '')
  })
})
