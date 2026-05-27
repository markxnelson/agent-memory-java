ALTER SESSION SET CONTAINER = FREEPDB1;

DECLARE
  v_user_count PLS_INTEGER;
BEGIN
  SELECT COUNT(*)
  INTO   v_user_count
  FROM   dba_users
  WHERE  username = 'MEMORY_APP';

  IF v_user_count > 0 THEN
    EXECUTE IMMEDIATE 'DROP USER memory_app CASCADE';
  END IF;
END;
/

EXIT
