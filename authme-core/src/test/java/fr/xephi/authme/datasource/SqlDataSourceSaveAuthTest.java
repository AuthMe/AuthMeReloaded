package fr.xephi.authme.datasource;

import com.zaxxer.hikari.HikariDataSource;
import fr.xephi.authme.TestHelper;
import fr.xephi.authme.data.auth.PlayerAuth;
import fr.xephi.authme.datasource.columnshandler.AuthMeColumnsHandler;
import fr.xephi.authme.datasource.columnshandler.PlayerAuthColumn;
import fr.xephi.authme.datasource.mysqlextensions.MySqlExtension;
import fr.xephi.authme.datasource.mysqlextensions.MySqlExtensionsFactory;
import fr.xephi.authme.settings.Settings;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.SQLException;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Test that {@link MySQL} and {@link PostgreSqlDataSource} do not report a successful
 * registration when the initial insert failed.
 */
class SqlDataSourceSaveAuthTest {

    private Settings settings;
    private HikariDataSource hikariDataSource;
    private MySqlExtensionsFactory extensionsFactory;
    private MySqlExtension extension;

    @BeforeEach
    void initializeMocks() {
        settings = mock(Settings.class);
        TestHelper.returnDefaultsForAllProperties(settings);
        hikariDataSource = mock(HikariDataSource.class);
        extension = mock(MySqlExtension.class);
        extensionsFactory = mock(MySqlExtensionsFactory.class);
        given(extensionsFactory.buildExtension(any(Columns.class))).willReturn(extension);
    }

    @Test
    void shouldReturnFalseForMySqlWhenInsertFailed() throws SQLException {
        // given
        MySQL mySql = new MySQL(settings, hikariDataSource, extensionsFactory);
        mySql.columnsHandler = columnsHandlerWithInsertResult(false);
        PlayerAuth auth = PlayerAuth.builder().name("test").build();

        // when
        boolean result = mySql.saveAuth(auth);

        // then
        assertThat(result, equalTo(false));
        verifyNoInteractions(hikariDataSource);
        verify(extension, never()).saveAuth(any(PlayerAuth.class), any(Connection.class));
    }

    @Test
    void shouldReturnTrueForMySqlWhenInsertSucceeded() throws SQLException {
        // given
        MySQL mySql = new MySQL(settings, hikariDataSource, extensionsFactory);
        mySql.columnsHandler = columnsHandlerWithInsertResult(true);
        Connection connection = mock(Connection.class);
        given(hikariDataSource.getConnection()).willReturn(connection);
        PlayerAuth auth = PlayerAuth.builder().name("test").build();

        // when
        boolean result = mySql.saveAuth(auth);

        // then
        assertThat(result, equalTo(true));
        verify(extension).saveAuth(auth, connection);
    }

    @Test
    void shouldReturnFalseForPostgreSqlWhenInsertFailed() throws SQLException {
        // given
        PostgreSqlDataSource postgreSql = new PostgreSqlDataSource(settings, hikariDataSource, extensionsFactory);
        postgreSql.columnsHandler = columnsHandlerWithInsertResult(false);
        PlayerAuth auth = PlayerAuth.builder().name("test").build();

        // when
        boolean result = postgreSql.saveAuth(auth);

        // then
        assertThat(result, equalTo(false));
        verifyNoInteractions(hikariDataSource);
        verify(extension, never()).saveAuth(any(PlayerAuth.class), any(Connection.class));
    }

    @Test
    void shouldReturnTrueForPostgreSqlWhenInsertSucceeded() throws SQLException {
        // given
        PostgreSqlDataSource postgreSql = new PostgreSqlDataSource(settings, hikariDataSource, extensionsFactory);
        postgreSql.columnsHandler = columnsHandlerWithInsertResult(true);
        Connection connection = mock(Connection.class);
        given(hikariDataSource.getConnection()).willReturn(connection);
        PlayerAuth auth = PlayerAuth.builder().name("test").build();

        // when
        boolean result = postgreSql.saveAuth(auth);

        // then
        assertThat(result, equalTo(true));
        verify(extension).saveAuth(auth, connection);
    }

    private static AuthMeColumnsHandler columnsHandlerWithInsertResult(boolean result) {
        AuthMeColumnsHandler columnsHandler = mock(AuthMeColumnsHandler.class);
        given(columnsHandler.insert(any(PlayerAuth.class), any(PlayerAuthColumn[].class))).willReturn(result);
        return columnsHandler;
    }
}
