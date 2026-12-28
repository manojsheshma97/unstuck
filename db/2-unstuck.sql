create role unstuck_app login password 'local';
create database unstuck owner unstuck_app;
-- Unstuck makes its tables itself, see Notebook.
