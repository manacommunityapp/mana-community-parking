Feature: Parking & EV Charging microservice API verification

  Background:
    * url baseUrl

  Scenario: Unauthenticated parking requests are rejected and authenticated users access slots and EV chargers
    * configure headers = null
    Given path '/api/parking/slots'
    When method GET
    Then match [401, 403] contains responseStatus

    Given path '/api/parking/slots'
    And header Authorization = 'Bearer ' + residentToken
    When method GET
    Then status 200

    Given path '/api/parking/ev/chargers'
    And header Authorization = 'Bearer ' + residentToken
    When method GET
    Then status 200

    Given path '/api/parking/ev/sessions/my'
    And header Authorization = 'Bearer ' + residentToken
    When method GET
    Then status 200
