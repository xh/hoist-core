/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.util

import org.hibernate.StaleObjectStateException
import org.hibernate.exception.ConstraintViolationException
import org.hibernate.exception.LockAcquisitionException
import org.springframework.dao.CannotAcquireLockException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.DuplicateKeyException
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.validation.BeanPropertyBindingResult
import spock.lang.Specification

import java.sql.SQLException
import java.sql.SQLIntegrityConstraintViolationException

/**
 * Tests which exceptions {@link GormUtils#isWriteConflict} treats as a lost race with a concurrent
 * write, and so worth a retry.
 */
class GormUtilsSpec extends Specification {

    def 'classifies #desc'() {
        expect:
        GormUtils.isWriteConflict(ex) == expected

        where:
        desc                                      | ex                                                             || expected
        'a Spring duplicate key'                  | new DuplicateKeyException('dup')                               || true
        'a unique violation, SQLState 23505'      | integrity(new SQLException('dup', '23505'))                    || true
        'a MySQL duplicate entry, code 1062'      | integrity(new SQLIntegrityConstraintViolationException('dup', '23000', 1062)) || true
        'a SQL Server duplicate key, code 2627'   | integrity(new SQLException('dup', '23000', 2627))              || true
        'a not-null violation, SQLState 23502'    | integrity(new SQLException('null', '23502'))                   || false
        'a foreign key violation, SQLState 23503' | integrity(new SQLException('fk', '23503'))                     || false
        'a MySQL foreign key failure, code 1452'  | integrity(new SQLException('fk', '23000', 1452))               || false
        'a bare integrity violation'              | new DataIntegrityViolationException('?')                       || false
        'a Spring optimistic lock failure'        | new OptimisticLockingFailureException('stale')                 || true
        'a Spring lock failure'                   | new CannotAcquireLockException('locked')                       || true
        'a Hibernate stale object'                | new StaleObjectStateException('Blob', 1L)                      || true
        'a Hibernate lock failure'                | new LockAcquisitionException('locked', new SQLException('x'))  || true
        'a wrapped conflict'                      | new RuntimeException('outer', new DuplicateKeyException('x')) || true
        'an unrelated exception'                  | new RuntimeException('boom')                                   || false
    }

    def 'a unique validation failure is a conflict only for an object not yet saved'() {
        expect:
        GormUtils.isWriteConflict(validationFailure(new Row(id: null), 'name', 'unique'))
        GormUtils.isWriteConflict(validationFailure(new Row(id: null), 'name', 'default.not.unique.message'))
        !GormUtils.isWriteConflict(validationFailure(new Row(id: 1L), 'name', 'unique'))
        !GormUtils.isWriteConflict(validationFailure(new Row(id: null), 'name', 'blank'))
    }

    def 'a cycle in the cause chain ends the walk'() {
        given:
        def a = new RuntimeException('a')
        def b = new RuntimeException('b', a)
        a.initCause(b)

        expect:
        !GormUtils.isWriteConflict(a)
    }

    //------------------------
    // Implementation
    //------------------------
    static class Row {
        Long id
        String name
    }

    private static Exception integrity(SQLException sqlEx) {
        new DataIntegrityViolationException('integrity', new ConstraintViolationException('violation', sqlEx, null))
    }

    private static Exception validationFailure(Row row, String field, String code) {
        def errors = new BeanPropertyBindingResult(row, 'row')
        errors.rejectValue(field, code)
        new grails.validation.ValidationException('Validation failed', errors)
    }
}
