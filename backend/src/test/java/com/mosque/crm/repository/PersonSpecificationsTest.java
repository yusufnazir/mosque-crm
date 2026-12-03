package com.mosque.crm.repository;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.mosque.crm.controller.PersonController;
import com.mosque.crm.dto.MemberFilterCriteria;
import com.mosque.crm.dto.PageResponse;
import com.mosque.crm.entity.Person;
import com.mosque.crm.service.PersonService;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class PersonSpecificationsTest {

    @Test
    void controllerPassesSeparateFieldsToTheSearch() throws Exception {
        PersonService service = mock(PersonService.class);
        when(service.getPersonsPaged(anyInt(), anyInt(), isNull(), anyString(), anyString(), any(MemberFilterCriteria.class)))
                .thenReturn(new PageResponse<>(List.of(), 0, 20, 0));

        standaloneSetup(new PersonController(service)).build()
                .perform(get("/persons/page").param("firstName", "Amina").param("lastName", "Rahman")
                        .param("email", "example.com").param("phone", "+597"))
                .andExpect(status().isOk());

        ArgumentCaptor<MemberFilterCriteria> criteria = ArgumentCaptor.forClass(MemberFilterCriteria.class);
        verify(service).getPersonsPaged(anyInt(), anyInt(), isNull(), anyString(), anyString(), criteria.capture());
        assertThat(criteria.getValue().getFirstName()).isEqualTo("Amina");
        assertThat(criteria.getValue().getLastName()).isEqualTo("Rahman");
        assertThat(criteria.getValue().getEmail()).isEqualTo("example.com");
        assertThat(criteria.getValue().getPhone()).isEqualTo("+597");
        assertThat(criteria.getValue().isEmpty()).isFalse();
    }

    @Test
    @SuppressWarnings("unchecked")
    void buildsCaseInsensitiveLiteralPredicatesForEachField() {
        MemberFilterCriteria criteria = new MemberFilterCriteria();
        criteria.setFirstName(" ALI ");
        criteria.setLastName("Rah%man");
        criteria.setEmail("A_B@example.com");
        criteria.setPhone("+597");
        Root<Person> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder builder = mock(CriteriaBuilder.class);
        Path<String> firstName = mock(Path.class);
        Path<String> lastName = mock(Path.class);
        Path<String> email = mock(Path.class);
        Path<String> phone = mock(Path.class);
        when(root.<String>get("firstName")).thenReturn(firstName);
        when(root.<String>get("lastName")).thenReturn(lastName);
        when(root.<String>get("email")).thenReturn(email);
        when(root.<String>get("phone")).thenReturn(phone);
        when(builder.lower(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(builder.like(any(), anyString(), org.mockito.ArgumentMatchers.anyChar())).thenReturn(mock(Predicate.class));

        PersonSpecifications.fromCriteria(criteria).toPredicate(root, query, builder);

        verify(builder).like(firstName, "%ali%", '\\');
        verify(builder).like(lastName, "%rah\\%man%", '\\');
        verify(builder).like(email, "%a\\_b@example.com%", '\\');
        verify(builder).like(phone, "%+597%", '\\');
        verify(builder).and(any(Predicate[].class));
    }

    /**
     * Regression: the database stores GEDCOM sex codes (M/F), while the UI submits
     * "male"/"female". A plain equality check matched nothing and produced an empty list.
     */
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void genderFilterMatchesStoredGedcomCodes() {
        MemberFilterCriteria criteria = new MemberFilterCriteria();
        criteria.setGender("female");
        Root<Person> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder builder = mock(CriteriaBuilder.class);
        Path<String> gender = mock(Path.class);
        when(root.<String>get("gender")).thenReturn(gender);
        when(builder.lower(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(gender.in(any(java.util.Collection.class))).thenReturn(mock(Predicate.class));

        PersonSpecifications.fromCriteria(criteria).toPredicate(root, query, builder);

        ArgumentCaptor<java.util.Collection<?>> captor = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(gender).in(captor.capture());
        java.util.Collection<String> variants = (java.util.Collection<String>) captor.getValue();
        assertThat(variants).containsExactlyInAnyOrder("female", "f", "v");
    }
}