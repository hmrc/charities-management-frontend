/*
 * Copyright 2026 HM Revenue & Customs
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package uk.gov.hmrc.charitiesmanagementfrontend.connectors

import connectors.ClaimsConnector
import com.github.tomakehurst.wiremock.client.WireMock
import com.github.tomakehurst.wiremock.client.WireMock.{aResponse, getRequestedFor, stubFor, urlEqualTo, verify}
import com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED
import org.scalatest.concurrent.PatienceConfiguration.Timeout
import play.api.libs.json.Json
import models.*
import org.scalatest.time.{Seconds, Span}
import org.scalatest.wordspec.AnyWordSpec
import play.api.http.Status.{BAD_REQUEST, INTERNAL_SERVER_ERROR, NOT_FOUND, OK}
import uk.gov.hmrc.http.HeaderCarrier
import utils.{ComponentSpecHelper, WiremockMethods}

class ClaimsConnectorISpec extends ComponentSpecHelper with WiremockMethods {

  private val connector                                = app.injector.instanceOf[ClaimsConnector]
  implicit override val patienceConfig: PatienceConfig = PatienceConfig(timeout = Span(5, Seconds))
  given HeaderCarrier                                  = HeaderCarrier()

  private val claimId          = "123"
  private val charityReference = "AB12345"
  private val agentReference   = "AGENT123"

  private val retryResponse = GetClaimsResponse(
    claimsCount = 1,
    claimsList = List(
      ClaimInfo(claimId, Some("1234567890"), Some("Test charity"))
    )
  )

  "retrieveUnsubmittedClaims" should {

    "throw an exception when backend returns 500" in {
      when(GET, "/charities-claims/claims")
        .thenReturn(INTERNAL_SERVER_ERROR)

      connector.retrieveUnsubmittedClaims.failed.futureValue(
        timeout = Timeout(Span(10, Seconds))
      ) shouldBe a[Exception]
    }

    "return claims after succeeding on second attempt" in {
      val url = "/charities-claims/claims"

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .inScenario("Claims second attempt")
          .whenScenarioStateIs(STARTED)
          .willReturn(aResponse().withStatus(INTERNAL_SERVER_ERROR))
          .willSetStateTo("Success")
      )

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .inScenario("Claims second attempt")
          .whenScenarioStateIs("Success")
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody(Json.stringify(Json.toJson(retryResponse)))
          )
      )

      connector.retrieveUnsubmittedClaims.futureValue(
        timeout = Timeout(Span(10, Seconds))
      ) shouldBe retryResponse

      verify(2, getRequestedFor(urlEqualTo(url)))
    }

    "return claims after succeeding on third attempt" in {
      val url = "/charities-claims/claims"

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .inScenario("Claims third attempt")
          .whenScenarioStateIs(STARTED)
          .willReturn(aResponse().withStatus(INTERNAL_SERVER_ERROR))
          .willSetStateTo("Second")
      )

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .inScenario("Claims third attempt")
          .whenScenarioStateIs("Second")
          .willReturn(aResponse().withStatus(499))
          .willSetStateTo("Success")
      )

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .inScenario("Claims third attempt")
          .whenScenarioStateIs("Success")
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody(Json.stringify(Json.toJson(retryResponse)))
          )
      )

      connector.retrieveUnsubmittedClaims.futureValue(
        timeout = Timeout(Span(10, Seconds))
      ) shouldBe retryResponse

      verify(3, getRequestedFor(urlEqualTo(url)))
    }

    "throw an exception after all retry attempts fail" in {
      val url = "/charities-claims/claims"

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .willReturn(aResponse().withStatus(INTERNAL_SERVER_ERROR))
      )

      connector.retrieveUnsubmittedClaims.failed.futureValue(
        timeout = Timeout(Span(10, Seconds))
      ) shouldBe a[Exception]

      verify(3, getRequestedFor(urlEqualTo(url)))
    }

    "throw an exception when backend returns malformed JSON" in {
      val url = "/charities-claims/claims"

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody("{ invalid json }")
          )
      )

      connector.retrieveUnsubmittedClaims.failed.futureValue(
        timeout = Timeout(Span(10, Seconds))
      ) shouldBe a[Exception]
    }

    "return claims when backend returns 200" in {

      val response =
        GetClaimsResponse(
          claimsCount = 1,
          claimsList = List(
            ClaimInfo(claimId, Some("1234567890"), Some("Test charity"))
          )
        )

      when(GET, "/charities-claims/claims")
        .thenReturn(OK, response)

      val result = connector.retrieveUnsubmittedClaims.futureValue

      result shouldBe response
    }
  }

  "getOrganisationName" should {

    "throw an exception when organisation backend returns 404" in {
      when(GET, s"/charities-claims/charities/organisations/$charityReference")
        .thenReturn(NOT_FOUND)

      connector
        .getOrganisationName(charityReference)
        .failed
        .futureValue(
          timeout = Timeout(Span(10, Seconds))
        ) shouldBe a[Exception]
    }

    "throw an exception when organisation backend returns 400 with valid error body" in {
      val url = s"/charities-claims/charities/organisations/$charityReference"

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .willReturn(
            aResponse()
              .withStatus(BAD_REQUEST)
              .withBody("""{"errorCode":"BAD_REQUEST"}""")
          )
      )

      connector
        .getOrganisationName(charityReference)
        .failed
        .futureValue(
          timeout = Timeout(Span(10, Seconds))
        ) shouldBe a[Exception]
    }

    "throw an exception when organisation backend returns malformed 400 error body" in {
      val url = s"/charities-claims/charities/organisations/$charityReference"

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .willReturn(
            aResponse()
              .withStatus(BAD_REQUEST)
              .withBody("{invalidJson}")
          )
      )

      connector
        .getOrganisationName(charityReference)
        .failed
        .futureValue(
          timeout = Timeout(Span(10, Seconds))
        ) shouldBe a[Exception]
    }

    "return organisation details when backend returns 200" in {

      val response =
        GetOrganisationReferenceResponse(
          organisationName = Some("Test Charity")
        )

      when(GET, s"/charities-claims/charities/organisations/$charityReference")
        .thenReturn(OK, response)

      val result = connector.getOrganisationName(charityReference).futureValue

      result shouldBe response
    }
  }

  "getAgentName" should {

    "throw an exception when agent backend returns 500" in {
      when(GET, s"/charities-claims/charities/agents/$agentReference")
        .thenReturn(INTERNAL_SERVER_ERROR)

      connector
        .getAgentName(agentReference)
        .failed
        .futureValue(
          timeout = Timeout(Span(10, Seconds))
        ) shouldBe a[Exception]
    }

    "return agent details after succeeding on third attempt" in {
      val url      = s"/charities-claims/charities/agents/$agentReference"
      val response = GetAgentReferenceResponse(agentName = "Test Agent")

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .inScenario("Agent third attempt")
          .whenScenarioStateIs(STARTED)
          .willReturn(aResponse().withStatus(INTERNAL_SERVER_ERROR))
          .willSetStateTo("Second")
      )

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .inScenario("Agent third attempt")
          .whenScenarioStateIs("Second")
          .willReturn(aResponse().withStatus(499))
          .willSetStateTo("Success")
      )

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .inScenario("Agent third attempt")
          .whenScenarioStateIs("Success")
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody(Json.stringify(Json.toJson(response)))
          )
      )

      connector
        .getAgentName(agentReference)
        .futureValue(
          timeout = Timeout(Span(10, Seconds))
        ) shouldBe response

      verify(3, getRequestedFor(urlEqualTo(url)))
    }

    "return agent details when backend returns 200" in {

      val response =
        GetAgentReferenceResponse(
          agentName = "Test Agent"
        )

      when(GET, s"/charities-claims/charities/agents/$agentReference")
        .thenReturn(OK, response)

      val result = connector.getAgentName(agentReference).futureValue

      result shouldBe response
    }
  }
}
